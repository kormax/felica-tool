package com.kormax.felicatool.service

import com.kormax.felicatool.authentication.AuthenticationOffer
import com.kormax.felicatool.authentication.AuthenticationProvider
import com.kormax.felicatool.authentication.AuthenticationProviderRegistry
import com.kormax.felicatool.authentication.AuthenticationProviderSession
import com.kormax.felicatool.authentication.OfferBoundAuthenticationTransport
import com.kormax.felicatool.authentication.SecureChannel
import com.kormax.felicatool.authentication.SystemProfile
import com.kormax.felicatool.felica.*
import com.kormax.felicatool.logging.ScanLog
import com.kormax.felicatool.nfc.NfcReaderException
import com.kormax.felicatool.nfc.NfcTargetUnavailableException
import com.kormax.felicatool.nfc.TransceiveErrorException
import com.kormax.felicatool.nfc.TransceiveTimeoutException
import com.kormax.felicatool.service.logging.CommunicationLogEntry
import com.kormax.felicatool.service.logging.CommunicationLogLayer
import com.kormax.felicatool.util.IcTypeRegistry
import com.kormax.felicatool.util.NodeMetadataProvider
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val PRESENCE_CHECK_ATTEMPTS = 5
private const val PRESENCE_CHECK_RETRY_DELAY_STEP_MS = 50L
private val REDISCOVERY_TIMEOUT: Duration = 2.5.seconds

private const val REDUCED_COMMAND_EXECUTION_ATTEMPTS = 2
internal const val STANDARD_COMMAND_EXECUTION_ATTEMPTS = 3
private const val SUPPORTED_COMMAND_EXECUTION_ATTEMPTS = 5
internal val COMMAND_EXECUTION_RETRY_DELAY: Duration = 5.milliseconds
private val LINK_RECOVERY_BUDGET: Duration = 3.5.seconds
private val AUTHENTICATION_SESSION_CLOSE_TIMEOUT: Duration = 3.seconds
internal val SYSTEM_CODE_WILDCARD: ByteArray = byteArrayOf(0xFF.toByte(), 0xFF.toByte())

internal class LiveAuthenticatedScope(
    val offer: AuthenticationOffer,
    val channel: SecureChannel,
    val transport: OfferBoundAuthenticationTransport,
)

internal class CommandExecutionScope(
    val idm: ByteArray,
    val systemCode: ByteArray?,
    /** 1-based command execution attempt index. */
    val attempt: Int,
)

internal class ScanSession
internal constructor(
    initialTarget: FeliCaTarget,
    val settings: ScanSettings,
    val nodeMetadataProvider: NodeMetadataProvider,
    val authenticationProviderRegistry: AuthenticationProviderRegistry? = null,
    initialContext: CardScanContext = CardScanContext(),
) {
    private var activeTarget: FeliCaTarget = initialTarget
    private val communicationLogMark = TimeSource.Monotonic.markNow()
    private val communicationLog = mutableListOf<CommunicationLogEntry>()

    val idm: ByteArray
        get() = activeTarget.idm.copyOf()

    val systemCode: ByteArray?
        get() = activeTarget.systemCode?.copyOf()

    val pmm: Pmm
        get() = Pmm(activeTarget.pmm.toByteArray())

    var context: CardScanContext = initialContext

    var scanContext: CardScanContext
        get() = context
        set(value) {
            context = value
        }

    fun updateSystemContext(index: Int, transform: (SystemScanContext) -> SystemScanContext) {
        scanContext =
            scanContext.copy(
                systemScanContexts =
                    scanContext.systemScanContexts.mapIndexed { systemIndex, current ->
                        if (systemIndex == index) transform(current) else current
                    },
            )
    }

    private var activeSystemCode: ByteArray? = null

    private var currentModeValue: Mode = Mode.Mode0
    val currentMode: Mode
        get() = currentModeValue

    private val authenticationWarmupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var authenticationSessions: Deferred<List<AuthenticationProviderSession>?>? = null
    private val authenticationSessionsLock = Mutex()
    private var ownedAuthenticationSessions: List<AuthenticationProviderSession>? = null
    private var authenticationSessionsClosed = false

    internal var liveAuthenticatedScope: LiveAuthenticatedScope? = null

    suspend fun releaseAuthenticatedScope() {
        val live = liveAuthenticatedScope ?: return
        liveAuthenticatedScope = null
        try {
            live.channel.close()
        } finally {
            try {
                live.transport.recoverMode0()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ScanLog.w(
                    "FeliCaAuth",
                    "Releasing authenticated scope: Mode 0 recovery failed",
                    error,
                )
            }
        }
    }

    fun warmAuthenticationProviderSessions(profiles: List<SystemProfile>) {
        if (profiles.isEmpty() || authenticationSessions != null) return
        val registry = authenticationProviderRegistry ?: return
        ScanLog.i(
            "FeliCaAuth",
            "Authentication provider warm-up dispatched for ${profiles.size} system(s)",
        )
        authenticationSessions = openAuthenticationProviderSessions(registry, profiles)
    }

    suspend fun authenticationProviderSessions(
        profiles: List<SystemProfile>,
    ): List<AuthenticationProviderSession>? {
        val sessions =
            authenticationSessions
                ?: openAuthenticationProviderSessions(
                        authenticationProviderRegistry ?: return null,
                        profiles,
                    )
                    .also { authenticationSessions = it }
        return try {
            sessions.await()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            ScanLog.w("FeliCaAuth", "Authentication providers could not be opened", error)
            null
        }
    }

    private fun openAuthenticationProviderSessions(
        registry: AuthenticationProviderRegistry,
        profiles: List<SystemProfile>,
    ): Deferred<List<AuthenticationProviderSession>?> = authenticationWarmupScope.async {
        val providers = if (profiles.isEmpty()) emptyList() else registry.providers()
        if (profiles.isNotEmpty() && providers.isEmpty()) {
            ScanLog.i("FeliCaAuth", "Authentication providers: none enabled")
            return@async null
        }
        val sessions = openSessions(providers, profiles)
        withContext(NonCancellable) {
            val owned = authenticationSessionsLock.withLock {
                if (!authenticationSessionsClosed) ownedAuthenticationSessions = sessions
                !authenticationSessionsClosed
            }
            if (owned) {
                sessions
            } else {
                sessions.forEach { closeWithTimeout(it) }
                null
            }
        }
    }

    private suspend fun openSessions(
        providers: List<AuthenticationProvider>,
        profiles: List<SystemProfile>,
    ): List<AuthenticationProviderSession> {
        ScanLog.i(
            "FeliCaAuth",
            "Authentication providers: opening ${providers.size} provider(s) for ${profiles.size} system(s)",
        )
        val sessions = mutableListOf<AuthenticationProviderSession>()
        try {
            for (provider in providers) {
                val session =
                    try {
                        provider.openSession(profiles)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        ScanLog.e(
                            "FeliCaAuth",
                            "${provider.descriptor.displayName}: session could not be opened",
                            error,
                        )
                        continue
                    }
                session?.let { sessions += it }
                    ?: ScanLog.i(
                        "FeliCaAuth",
                        "${provider.descriptor.displayName}: no matching credentials",
                    )
            }
        } catch (error: Throwable) {
            withContext(NonCancellable) { sessions.forEach { closeWithTimeout(it) } }
            throw error
        }
        ScanLog.i(
            "FeliCaAuth",
            "Authentication providers: opened ${sessions.size} usable session(s)",
        )
        return sessions
    }

    suspend fun closeAuthenticationProviderSessions() {
        authenticationSessions = null
        withContext(NonCancellable) {
            val sessions = authenticationSessionsLock.withLock {
                authenticationSessionsClosed = true
                ownedAuthenticationSessions.also { ownedAuthenticationSessions = null }
            }
            authenticationWarmupScope.cancel()
            sessions?.forEach { closeWithTimeout(it) }
        }
    }

    private suspend fun closeWithTimeout(
        session: AuthenticationProviderSession,
    ) {
        val finished =
            withTimeoutOrNull(AUTHENTICATION_SESSION_CLOSE_TIMEOUT) {
                try {
                    session.close()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    ScanLog.w(
                        "FeliCaAuth",
                        "${session.descriptor.displayName}: closing session failed",
                        error,
                    )
                }
                true
            }
        if (finished == null) {
            ScanLog.w("FeliCaAuth", "${session.descriptor.displayName}: closing session timed out")
        }
    }

    fun contextSnapshot(): CardScanContext =
        context.copy(communicationLog = communicationLog.toList())

    private fun isSupported(command: FelicaCommand<*>): Boolean {
        val commands = scanContext.commands
        val capability =
            when (command) {
                is PollingCommand -> commands.polling
                is RequestResponseCommand -> commands.requestResponse
                is RequestSystemCodeCommand -> commands.requestSystemCode
                is RequestSpecificationVersionCommand -> commands.requestSpecificationVersion
                is GetSystemStatusCommand -> commands.getSystemStatus
                is RequestCodeListCommand -> commands.requestCodeList
                is SearchServiceCodeCommand -> commands.searchServiceCode
                is RequestServiceCommand -> commands.requestService
                is RequestServiceV2Command -> commands.requestServiceV2
                is SetParameterCommand -> commands.setParameter
                is GetContainerIssueInformationCommand -> commands.getContainerIssueInformation
                is RequestProductInformationCommand -> commands.requestProductInformation
                is GetContainerIdCommand -> commands.getContainerId
                is EchoCommand -> commands.echo
                is ResetModeCommand -> commands.resetMode
                is GetNodePropertyCommand -> commands.getNodeProperty
                is RequestBlockInformationCommand -> commands.requestBlockInformation
                is RequestBlockInformationExCommand -> commands.requestBlockInformationEx
                is ReadWithoutEncryptionCommand -> commands.readWithoutEncryption
                is WriteWithoutEncryptionCommand -> commands.writeWithoutEncryption
                is GetAreaInformationCommand -> commands.getAreaInformation
                is GetContainerPropertyCommand -> commands.getContainerProperty
                is Authentication1Des.Command -> commands.authentication1Des
                is Authentication1AesCommand -> commands.authentication1Aes
                is InternalAuthenticateAndReadCommand -> commands.internalAuthenticateAndRead
                else -> null
            }
        return capability?.supported == CommandSupport.SUPPORTED
    }

    private fun requiresAuthenticatedSession(command: FelicaCommand<*>): Boolean =
        command is Authentication2Des.Command || command is EncryptedCommand<*>

    fun supportCheckAttempts(command: String, property: String = "supported"): Int {
        if (!settings.enableIcCodeScanHeuristics) return STANDARD_COMMAND_EXECUTION_ATTEMPTS

        val cardPmm = pmm
        val expected =
            IcTypeRegistry.getCommandSupport(cardPmm.icType, cardPmm.romType, command, property)
        val attempts =
            when (expected) {
                CommandSupport.SUPPORTED -> SUPPORTED_COMMAND_EXECUTION_ATTEMPTS
                CommandSupport.UNSUPPORTED -> REDUCED_COMMAND_EXECUTION_ATTEMPTS
                CommandSupport.UNKNOWN -> STANDARD_COMMAND_EXECUTION_ATTEMPTS
            }
        if (expected != CommandSupport.UNKNOWN) {
            ScanLog.d(
                "CardScanService",
                "IC ${cardPmm.icCode.toHexString()}: $command.$property expected $expected; up to $attempts attempts",
            )
        }
        return attempts
    }

    /** Call after the step's normal prerequisites so their results take precedence. */
    fun skipIfUnsupportedBySpecificationVersion(
        reason: String,
        condition: (SpecificationVersion) -> Boolean,
    ) {
        if (!settings.enableSpecificationVersionScanHeuristics) return
        if (context.commands.requestSpecificationVersion.supported != CommandSupport.SUPPORTED) {
            return
        }
        val version = context.specificationVersion ?: return
        if (condition(version)) {
            throw StepSkipped(reason)
        }
    }

    suspend fun determineCommandLimit(
        command: String,
        property: String,
        maximum: Int,
        probe: suspend (Int) -> Boolean,
    ): Int {
        val cardPmm = pmm
        val hint =
            if (settings.enableIcCodeScanHeuristics) {
                IcTypeRegistry.getCommandLimit(cardPmm.icType, cardPmm.romType, command, property)
                    ?.takeIf { it in 1..maximum }
            } else null
        if (hint != null) {
            ScanLog.d(
                "CardScanService",
                "IC ${cardPmm.icCode.toHexString()}: $command.$property expected $hint; verifying limit",
            )
        }

        // Zero means no positive value has succeeded. maximum + 1 is the protocol boundary.
        var lowerBound = 0
        var upperBound = maximum + 1
        var candidate = hint ?: maximum
        while (upperBound - lowerBound > 1) {
            val success = probe(candidate)
            ScanLog.d(
                "CardScanService",
                "$command.$property: $candidate ${if (success) "succeeded" else "failed"}",
            )
            if (success) {
                lowerBound = candidate
            } else {
                upperBound = candidate
            }
            candidate =
                if (success && candidate == hint) candidate + 1 else (lowerBound + upperBound) / 2
        }
        return lowerBound
    }

    suspend fun <T : FelicaResponse> executeCommand(
        withSelectedSystemCode: ByteArray? = null,
        withResetToMode0: Boolean = false,
        withPresenceChecking: Boolean = true,
        attempts: Int? = null,
        retryDelay: Duration = COMMAND_EXECUTION_RETRY_DELAY,
        createCommand: CommandExecutionScope.() -> FelicaCommand<T>,
    ): T =
        executeCommand(
            withSelectedSystemCode = withSelectedSystemCode,
            withResetToMode0 = withResetToMode0,
            withPresenceChecking = withPresenceChecking,
            attempts = attempts,
            retryDelay = { retryDelay },
            createCommand = createCommand,
        )

    suspend fun <T : FelicaResponse> executeCommand(
        withSelectedSystemCode: ByteArray? = null,
        withResetToMode0: Boolean = false,
        withPresenceChecking: Boolean = true,
        attempts: Int? = null,
        retryDelay: CommandExecutionScope.() -> Duration,
        createCommand: CommandExecutionScope.() -> FelicaCommand<T>,
    ): T {
        require(attempts == null || attempts >= 1) {
            "Command execution attempts must be at least 1"
        }
        val selectedSystemCode = withSelectedSystemCode?.copyOf()
        selectedSystemCode?.let {
            require(it.size == 2) { "Selected system code must be exactly 2 bytes" }
        }

        var lastException: Exception? = null
        var lastCommandLabel = "FeliCa command"
        var commandWasSent = false

        val startedAt = TimeSource.Monotonic.markNow()
        var maxAttempts = attempts ?: STANDARD_COMMAND_EXECUTION_ATTEMPTS
        var canExceedAttempts = false
        var canResend = true
        var isLinkDropped = false
        var attempt = 0
        while (true) {
            var attemptCommandLabel = "system activation"
            var attemptCommandWasSent = false
            var attemptCommandIdm: ByteArray? = null
            var response: T? = null
            var failure: Exception? = null

            if (!activeTarget.isAvailable) isLinkDropped = true
            ensureActiveTargetAvailable()
            try {
                if (selectedSystemCode != null && shouldSelectSystemCode(selectedSystemCode)) {
                    selectSystemCode(selectedSystemCode)
                }

                val scope =
                    CommandExecutionScope(
                        idm = resolveCurrentIdm(selectedSystemCode),
                        systemCode = selectedSystemCode?.copyOf(),
                        attempt = attempt + 1,
                    )
                val command = scope.createCommand()
                if (attempts == null && isSupported(command)) {
                    maxAttempts = SUPPORTED_COMMAND_EXECUTION_ATTEMPTS
                    canExceedAttempts = true
                }
                canResend = !requiresAuthenticatedSession(command)
                if (!canResend && currentMode == Mode.Mode0) {
                    throw NfcTargetUnavailableException("Authenticated session was lost")
                }
                lastCommandLabel = command.messageName
                attemptCommandLabel = lastCommandLabel
                attemptCommandIdm = (command as? FelicaCommandWithIdm<*>)?.idm?.copyOf()

                commandWasSent = true
                attemptCommandWasSent = true

                response = transceive(command, selectedSystemCode = selectedSystemCode)
            } catch (e: CancellationException) {
                attemptCommandWasSent = false
                throw e
            } catch (e: NfcTargetUnavailableException) {
                attemptCommandWasSent = false
                failure = e
            } catch (e: Exception) {
                failure = e
            } finally {
                if (withResetToMode0 && attemptCommandWasSent) {
                    resetToMode0OrThrow(
                        authenticatedSystemCode = selectedSystemCode,
                        authenticatedSystemIdm = attemptCommandIdm,
                    )
                }
            }

            response?.let {
                return it
            }

            val attemptFailure =
                failure ?: RuntimeException("$attemptCommandLabel failed without an exception")
            if (
                attemptFailure !is TransceiveTimeoutException &&
                    attemptFailure !is TransceiveErrorException &&
                    attemptFailure !is NfcTargetUnavailableException
            ) {
                throw attemptFailure
            }

            lastException = attemptFailure
            if (attemptFailure is NfcTargetUnavailableException) isLinkDropped = true else attempt++
            val canRetry =
                when {
                    !isLinkDropped -> attempt < maxAttempts
                    !canResend || startedAt.elapsedNow() >= LINK_RECOVERY_BUDGET -> false
                    else -> canExceedAttempts || attempt < maxAttempts
                }
            if (!canRetry) {
                break
            }
            if (attemptFailure is NfcTargetUnavailableException) {
                continue
            }

            val delayScope =
                CommandExecutionScope(
                    idm = resolveCurrentIdm(selectedSystemCode),
                    systemCode = selectedSystemCode?.copyOf(),
                    attempt = attempt,
                )
            val delayDuration = delayScope.retryDelay()
            require(!delayDuration.isNegative()) { "Retry delay must not be negative" }
            ScanLog.w(
                "CardScanService",
                "$attemptCommandLabel attempt $attempt failed; retrying",
                attemptFailure,
            )
            delay(delayDuration)
        }

        val cause =
            lastException ?: RuntimeException("$lastCommandLabel failed without an exception")
        if (withPresenceChecking && cause !is NfcTargetUnavailableException) {
            if (!withResetToMode0 || !commandWasSent) {
                confirmCardPresence(withSelectedSystemCode = selectedSystemCode)
            }
        }

        if (cause is TransceiveErrorException) {
            throw cause
        }
        if (cause !is TransceiveTimeoutException) {
            throw cause
        }

        throw TransceiveTimeoutException(
            message = "No response from target after $attempt attempt(s)",
            cause = cause,
        )
    }

    suspend fun handleDiscoveredSystemCodes(
        discoveredSystemCodes: List<ByteArray>,
    ): List<SystemScanContext> {
        val allSystemCodes = discoveredSystemCodes.toUniqueByteArrays()
        val updatedSystemContexts = mutableListOf<SystemScanContext>()

        allSystemCodes.forEach { systemCode ->
            val existingContext =
                scanContext.systemScanContexts.find {
                    it.systemCode?.contentEquals(systemCode) == true
                }

            if (existingContext != null) {
                updatedSystemContexts.add(existingContext)
            } else {
                val canPoll =
                    try {
                        executeCommand { PollingCommand(systemCode = systemCode) }
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: NfcTargetUnavailableException) {
                        throw e
                    } catch (e: Exception) {
                        ScanLog.d(
                            "CardScanService",
                            "Skipping system ${systemCode.toHexString().uppercase()} - polling failed: ${e.message}",
                        )
                        false
                    }

                if (canPoll) {
                    updatedSystemContexts.add(
                        SystemScanContext(
                            systemCode = systemCode.copyOf(),
                            nodes = emptyList(),
                            idm = activeTarget.idm.copyOf(),
                        ),
                    )
                }
            }
        }

        return updatedSystemContexts
    }

    private suspend fun ensureActiveTargetAvailable() {
        if (activeTarget.isAvailable) {
            return
        }

        activeTarget = dropAndRediscover(activeTarget)
        resetCurrentMode()
        ScanLog.w("CardScanService", "Card rediscovered")
    }

    private suspend fun <T : FelicaResponse> transceive(
        command: FelicaCommand<T>,
        selectedSystemCode: ByteArray? = null,
        timeout: Duration? = null,
    ): T {
        val commandBytes = command.toByteArray()
        log(command)
        updateStateAfterCommandSent(command, selectedSystemCode)

        val responseBytes =
            try {
                activeTarget.transceive(
                    commandBytes,
                    timeout ?: activeTarget.inferTimeout(command),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: NfcReaderException) {
                throw e
            } catch (e: Exception) {
                throw TransceiveErrorException(cause = e)
            }

        val response = command.responseFromByteArray(responseBytes)
        log(response)
        updateStateAfterResponse(command, response)
        return response
    }

    private suspend fun selectSystemCode(systemCode: ByteArray): PollingResponse {
        require(systemCode.size == 2) { "System code must be exactly 2 bytes" }
        val selectedSystemCode = systemCode.copyOf()
        val pollingCommand =
            PollingCommand(
                systemCode = selectedSystemCode,
                requestCode = RequestCode.NO_REQUEST,
                timeSlot = TimeSlot.SLOT_1,
            )

        return transceive(pollingCommand)
    }

    private fun shouldSelectSystemCode(systemCode: ByteArray): Boolean {
        val currentSystemCode = activeTarget.systemCode ?: return true
        return if (systemCode.sameBytes(SYSTEM_CODE_WILDCARD)) {
            scanContext.isReduced(currentSystemCode)
        } else {
            !currentSystemCode.contentEquals(systemCode)
        }
    }

    suspend fun recoverMode0(systemCode: ByteArray?, idm: ByteArray?) {
        if (currentModeValue == Mode.Mode0) return
        resetToMode0OrThrow(systemCode?.copyOf(), idm?.copyOf())
    }

    private suspend fun resetToMode0OrThrow(
        authenticatedSystemCode: ByteArray?,
        authenticatedSystemIdm: ByteArray?,
    ) {
        if (
            authenticatedSystemIdm != null &&
                scanContext.commands.resetMode.supported == CommandSupport.SUPPORTED
        ) {
            try {
                val resetModeCommand = ResetModeCommand(authenticatedSystemIdm)
                transceive(resetModeCommand)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: NfcTargetUnavailableException) {
                ensureActiveTargetAvailable()
                return
            } catch (e: Exception) {
                ScanLog.w("CardScanService", "Reset Mode command failed; falling back", e)
            }
        }

        val alternativeSystemCode =
            if (scanContext.systemScanContexts.size > 1) {
                scanContext.systemScanContexts
                    .firstOrNull { context ->
                        !context.systemCode.sameBytes(authenticatedSystemCode)
                    }
                    ?.systemCode
                    ?.copyOf()
            } else {
                null
            }

        if (alternativeSystemCode != null) {
            try {
                selectSystemCode(alternativeSystemCode)
                authenticatedSystemCode?.let { selectSystemCode(it) }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: NfcTargetUnavailableException) {
                ensureActiveTargetAvailable()
                return
            } catch (e: Exception) {
                ScanLog.w(
                    "CardScanService",
                    "Alternate-system polling reset failed; falling back to field reset",
                    e,
                )
            }
        }

        activeTarget = dropAndRediscover(activeTarget)
        resetCurrentMode()
    }

    private suspend fun confirmCardPresence(
        withSelectedSystemCode: ByteArray? = null,
        maxAttempts: Int = PRESENCE_CHECK_ATTEMPTS,
    ) {
        var lastException: Exception? = null

        var attempt = 1
        while (attempt <= maxAttempts) {
            ensureActiveTargetAvailable()
            val isReduced = scanContext.isReduced(activeTarget.systemCode)
            try {
                if (
                    !isReduced &&
                        scanContext.commands.requestResponse.supported ==
                            CommandSupport.SUPPORTED &&
                        // On devices with ST chips, IC 24 seems to struggle with request response
                        pmm.icType != 0x24.toByte()
                ) {
                    transceive(RequestResponseCommand(activeTarget.idm))
                    return
                }

                if (withSelectedSystemCode.sameBytes(SYSTEM_CODE_WILDCARD)) {
                    selectSystemCode(SYSTEM_CODE_WILDCARD)
                    return
                }

                if (
                    !isReduced &&
                        scanContext.commands.requestService.supported == CommandSupport.SUPPORTED
                ) {
                    val probeService = Service(0, ServiceAttribute.RandomRoWithoutKey)
                    transceive(RequestServiceCommand(activeTarget.idm, arrayOf(probeService.code)))
                    return
                }

                selectSystemCode(
                    withSelectedSystemCode ?: activeTarget.systemCode ?: SYSTEM_CODE_WILDCARD,
                )
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: NfcTargetUnavailableException) {
                ensureActiveTargetAvailable()
                return
            } catch (e: Exception) {
                lastException = e
                ScanLog.w(
                    "CardScanService",
                    "Card presence check attempt $attempt failed",
                    e,
                )
                delay(PRESENCE_CHECK_RETRY_DELAY_STEP_MS * attempt)
            }
            attempt++
        }

        throw NfcTargetUnavailableException(CardScanService.CARD_LOST_MESSAGE, lastException)
    }

    private fun resolveCurrentIdm(systemCode: ByteArray?): ByteArray {
        val contextIdm =
            if (systemCode != null && !systemCode.sameBytes(SYSTEM_CODE_WILDCARD)) {
                scanContext.systemScanContexts
                    .firstOrNull { context -> context.systemCode.sameBytes(systemCode) }
                    ?.idm
            } else {
                null
            }

        return (contextIdm ?: activeTarget.idm).copyOf()
    }

    private fun updateStateAfterResponse(command: FelicaCommand<*>, response: FelicaResponse) {
        when {
            command is PollingCommand && response is PollingResponse -> {
                activeTarget.currentIdm = response.idm.copyOf()
                activeTarget.currentSystemCode =
                    when {
                        command.requestCode == RequestCode.SYSTEM_CODE_REQUEST &&
                            response.hasRequestData -> response.systemCode.copyOf()
                        !command.systemCode.sameBytes(SYSTEM_CODE_WILDCARD) ->
                            command.systemCode.copyOf()
                        else -> null
                    }
                updateSystemContextIdm(command, response)
                resetModeIfPollingSelectedDifferentSystem(command)
            }
            command is FelicaCommandWithIdm<*> -> {
                val commandIdm = command.idm.copyOf()
                if (!activeTarget.currentIdm.contentEquals(commandIdm)) {
                    activeTarget.currentSystemCode = null
                }
                activeTarget.currentIdm = commandIdm
            }
        }

        if (command is ResetModeCommand && response is ResetModeResponse) {
            resetCurrentMode()
        }
    }

    private fun resetModeIfPollingSelectedDifferentSystem(command: PollingCommand) {
        if (currentModeValue == Mode.Mode0) {
            return
        }

        val resolvedPolledSystemCode =
            command.systemCode.takeUnless { it.sameBytes(SYSTEM_CODE_WILDCARD) }
        if (!activeSystemCode.sameBytes(resolvedPolledSystemCode)) {
            resetCurrentMode()
        }
    }

    private fun updateSystemContextIdm(command: PollingCommand, response: PollingResponse) {
        if (scanContext.systemScanContexts.isEmpty()) {
            return
        }

        val requestedSystemCode = command.systemCode
        var updated = false
        val updatedContexts =
            scanContext.systemScanContexts.mapIndexed { index, context ->
                val shouldUpdate =
                    when {
                        !requestedSystemCode.sameBytes(SYSTEM_CODE_WILDCARD) ->
                            context.systemCode.sameBytes(requestedSystemCode)
                        scanContext.primarySystemCode != null ->
                            context.systemCode.sameBytes(scanContext.primarySystemCode)
                        scanContext.systemScanContexts.size == 1 -> index == 0
                        else -> false
                    }
                if (shouldUpdate && context.idm?.contentEquals(response.idm) != true) {
                    updated = true
                    context.copy(idm = response.idm.copyOf())
                } else {
                    context
                }
            }

        if (updated) {
            scanContext = scanContext.copy(systemScanContexts = updatedContexts)
        }
    }

    private fun updateStateAfterCommandSent(
        command: FelicaCommand<*>,
        selectedSystemCode: ByteArray?,
    ) {
        val mode =
            when (command) {
                is Authentication1Des.Command -> Mode.Mode1.Des
                is Authentication2Des.Command -> Mode.Mode2.Des
                is Authentication1AesCommand -> Mode.Mode1.Aes
                is InternalAuthenticateAndReadCommand -> Mode.Mode1.AesMac
                else -> null
            } ?: return

        activeSystemCode =
            selectedSystemCode?.takeUnless { it.sameBytes(SYSTEM_CODE_WILDCARD) }?.copyOf()
        currentModeValue = mode
    }

    private fun resetCurrentMode() {
        activeSystemCode = null
        currentModeValue = Mode.Mode0
    }

    internal fun log(
        message: Any,
        layer: CommunicationLogLayer = CommunicationLogLayer.WIRE,
    ) {
        communicationLog +=
            CommunicationLogEntry(
                timestamp = communicationLogMark.elapsedNow().inWholeNanoseconds,
                message = message,
                layer = layer,
            )
    }
}

private suspend fun dropAndRediscover(target: FeliCaTarget): FeliCaTarget {
    val initialIdm = target.initialIdm.copyOf()
    val rediscoveredTarget =
        try {
            target.drop()
            target.readerSession.discoverFeliCaTarget(timeout = REDISCOVERY_TIMEOUT)
        } catch (e: TimeoutCancellationException) {
            throw NfcTargetUnavailableException("card was not rediscovered", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val details = e.message ?: e::class.simpleName ?: "Unknown error"
            throw NfcTargetUnavailableException("rediscovery failed: $details", e)
        }

    if (!rediscoveredTarget.initialIdm.contentEquals(initialIdm)) {
        throw NfcTargetUnavailableException("rediscovered a different card")
    }

    return rediscoveredTarget
}
