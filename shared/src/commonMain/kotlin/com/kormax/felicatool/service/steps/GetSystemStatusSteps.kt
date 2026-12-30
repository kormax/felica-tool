package com.kormax.felicatool.service.steps

import com.kormax.felicatool.felica.*
import com.kormax.felicatool.service.*
import com.kormax.felicatool.ui.ScanStepIcon

internal object GetSystemStatusDetermineSupportedStep :
    CommandSupportScanStep(
        id = "get_system_status_determine_supported",
        title = "Get System Status - Supported",
        description = "Check whether Get System Status is available",
        icon = ScanStepIcon.INFO,
    ) {
    override fun readSupport(context: CardScanContext): CommandSupport =
        context.commands.getSystemStatus.supported

    override fun writeSupport(
        context: CardScanContext,
        support: CommandSupport,
    ): CardScanContext = context.withCommands {
        copy(getSystemStatus = getSystemStatus.copy(supported = support))
    }

    override suspend fun ScanSession.perform(): StepOutput {
        val response =
            executeCommand(
                attempts = supportCheckAttempts("get_system_status"),
                withSelectedSystemCode = SYSTEM_CODE_WILDCARD,
            ) {
                GetSystemStatusCommand(idm)
            }

        return StepOutput(
            buildString {
                appendLine("Get System Status command is supported (response received)")
                appendLine("Status Flags: ${formatStatus(response, prefix = "")}")
                appendLine("Format Version: 0x${byteToHex(response.systemStatus.formatVersion)}")
            }
                .trim(),
        )
    }
}

internal object GetSystemStatusDetermineTrailingDataSupportedStep :
    CommandTrailingDataSupportedScanStep<GetSystemStatusResponse>(
        id = "get_system_status_determine_trailing_data_supported",
        title = "Get System Status - Trailing Data Supported",
        description = "Check whether Get System Status accepts trailing data bytes",
        icon = ScanStepIcon.SEARCH,
        commandKey = "get_system_status",
        commandName = "Get System Status",
    ) {
    override fun readSupport(context: CardScanContext): CommandSupport =
        context.commands.getSystemStatus.supported

    override fun writeTrailingDataSupport(
        context: CardScanContext,
        support: CommandSupport,
    ): CardScanContext = context.withCommands {
        copy(getSystemStatus = getSystemStatus.copy(trailingDataSupported = support))
    }

    override fun ScanSession.createCommand(
        scope: CommandExecutionScope,
        trailingData: ByteArray,
    ): FelicaCommand<GetSystemStatusResponse> =
        GetSystemStatusCommand(idm = scope.idm, trailingData = trailingData)

    override fun responseLines(response: GetSystemStatusResponse): List<String> =
        listOf(
            "Status Flags: ${formatStatus(response, prefix = "")}",
            "Format Version: 0x${byteToHex(response.systemStatus.formatVersion)}",
        )
}

internal object GetSystemStatusesStep :
    ScanStep(
        id = "get_system_statuses",
        title = "Get System Statuses",
        description = "Get system statuses for discovered systems",
        icon = ScanStepIcon.INFO,
    ) {
    override val collectsCardData = true

    override fun commandSupport(context: CardScanContext): CommandSupport =
        context.commands.getSystemStatus.supported

    override suspend fun ScanSession.perform(): StepOutput {
        if (scanContext.regularSystemContexts.isEmpty()) {
            throw StepPreconditionNotMet(
                "No systems have been discovered. Please run system discovery first.",
            )
        }

        val results = mutableListOf<String>()

        // Process each system context separately
        for ((contextIndex, systemContext) in scanContext.systemScanContexts.withIndex()) {
            if (scanContext.isReduced(systemContext.systemCode)) continue
            val systemCodeHex = systemContext.systemCode?.toHexString()?.uppercase() ?: "unknown"

            val getSystemStatusResponse =
                executeCommand(withSelectedSystemCode = systemContext.systemCode) {
                    GetSystemStatusCommand(idm)
                }

            updateSystemContext(contextIndex) {
                it.copy(systemStatus = getSystemStatusResponse.systemStatus)
            }

            // Build result for this system
            val systemResult = buildString {
                appendLine("System ${contextIndex + 1} ($systemCodeHex):")
                appendLine(
                    "  Status Flags: ${formatStatus(getSystemStatusResponse, prefix = "")}",
                )
                appendLine(
                    "  Format Version: 0x${byteToHex(getSystemStatusResponse.systemStatus.formatVersion)}",
                )

                val systemStatusBytes = getSystemStatusResponse.systemStatus.toByteArray()
                val statusData = systemStatusBytes.copyOfRange(1, systemStatusBytes.size)
                if (statusData.isNotEmpty()) {
                    appendLine("  Data: ${statusData.toHexString()}")
                } else {
                    appendLine("  Data: None")
                }
            }

            results.add(systemResult)
        }

        return StepOutput(
            buildString {
                appendLine("System Statuses:")
                appendLine("Processed ${scanContext.regularSystemContexts.size} system(s)")
                appendLine()
                results.forEach { result -> appendLine(result) }
            }
                .trim(),
        )
    }
}
