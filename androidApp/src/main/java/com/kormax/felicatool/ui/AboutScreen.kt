package com.kormax.felicatool.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kormax.felicatool.AppBarMenu
import com.kormax.felicatool.AppBarMenuGroup
import com.kormax.felicatool.R
import com.kormax.felicatool.device.*
import com.kormax.felicatool.device.android.AndroidDeviceInfo
import com.kormax.felicatool.device.android.BuildInfo
import com.kormax.felicatool.util.ExportUtils
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AboutScreen(onBackPressed: () -> Unit) {
    BackHandler(onBack = onBackPressed)
    val state by KeystoreCapabilities.measurements.collectAsState()
    val context = LocalContext.current
    val info = remember { AndroidDeviceInfo.of(context) }
    val device by remember { info.detectDevice() }.collectAsState(null)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBackPressed) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    AppBarMenu(icon = Icons.Filled.Share, label = "Share") { dismiss ->
                        val current = device
                        val profile = (state as? MeasurementState.Ready)?.profile
                        AppBarMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                            DropdownMenuItem(
                                text = { Text("Share info") },
                                leadingIcon = {
                                    Icon(Icons.Filled.Info, contentDescription = null)
                                },
                                shape = MenuDefaults.standaloneItemShape,
                                enabled = current?.isComplete == true && profile != null,
                                onClick = {
                                    dismiss()
                                    if (current?.isComplete == true && profile != null)
                                        ExportUtils.shareDeviceInfo(
                                            context,
                                            info.app,
                                            current,
                                            profile,
                                        )
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                IdentityCard(
                    "FeliCa Tool",
                    "Version ${info.app.versionName} (${info.app.versionCode})",
                    R.drawable.ic_launcher_foreground,
                    app = true,
                )
            }
            item {
                IdentityCard(
                    info.build.model,
                    "Android ${info.build.androidVersion} (API $androidApiVersion)",
                    R.drawable.ic_smartphone,
                    detail =
                        info.build.securityPatch
                            .takeIf { it.isNotBlank() }
                            ?.let { "Security patch $it" },
                )
            }
            item { NfcServiceCard(device?.nfcService) }
            item { NfcControllerCard(device?.nfcController) }
            item { SecureElementCard(device?.secureElements) }
            item { OsaifuKeitaiCard(device) }
            when (val result = state) {
                is MeasurementState.Measuring ->
                    item {
                        ListItem(leadingContent = { LoadingIndicator(Modifier.size(32.dp)) }) {
                            Text(result.detail)
                        }
                    }
                MeasurementState.Failed ->
                    item {
                        ListItem(
                            trailingContent = {
                                TextButton(onClick = { KeystoreCapabilities.start(context) }) {
                                    Text("Retry")
                                }
                            },
                        ) {
                            Text("Keystore measurements unavailable")
                        }
                    }
                is MeasurementState.Ready -> {
                    for (backend in result.profile.backends) {
                        item(backend.backend.name) {
                            BackendCard(backend, result, info.build) {
                                KeystoreCapabilities.refresh(context, backend.backend)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IdentityCard(
    title: String,
    subtitle: String,
    icon: Int,
    app: Boolean = false,
    detail: String? = null,
    loading: Boolean = false,
    onShowDetails: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth()
            .animateContentSize()
            .clip(MaterialTheme.shapes.extraLarge)
            .then(
                if (onShowDetails == null) Modifier
                else
                    Modifier.combinedClickable(
                        role = Role.Button,
                        onClickLabel = "Show $title details",
                        onLongClick = onShowDetails,
                        onClick = onShowDetails,
                    ),
            ),
        shape = MaterialTheme.shapes.extraLarge,
        colors =
            CardDefaults.cardColors(
                containerColor = if (app) scheme.primaryContainer else scheme.surfaceContainer,
            ),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = if (app) 14.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (app) scheme.primary else scheme.secondaryContainer,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (loading) LoadingIndicator(Modifier.size(32.dp))
                    else Icon(painterResource(icon), null, Modifier.size(if (app) 48.dp else 28.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style =
                        if (app) MaterialTheme.typography.headlineSmall
                        else MaterialTheme.typography.titleLarge,
                    fontWeight = if (app) FontWeight.SemiBold else FontWeight.Medium,
                )
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            if (onShowDetails != null)
                IconButton(onClick = onShowDetails) {
                    Icon(Icons.Filled.Info, "Show $title details")
                }
        }
    }
}

@Composable
private fun DetailsCard(
    title: String,
    subtitle: String,
    icon: Int,
    detail: String?,
    loading: Boolean,
    details: (@Composable ColumnScope.() -> Unit)?,
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    IdentityCard(
        title,
        subtitle,
        icon,
        detail = detail,
        loading = loading,
        onShowDetails = if (details == null) null else ({ showDetails = true }),
    )
    if (showDetails && details != null) {
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text(title) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    content = details,
                )
            },
            confirmButton = {
                TextButton(onClick = { showDetails = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun NfcServiceCard(info: NfcServiceInfo?) {
    val active = info?.active
    val packages = active?.let(::listOf) ?: info?.packages.orEmpty()
    DetailsCard(
        "NFC service",
        when {
            info == null -> "Checking"
            active == null -> "Unknown"
            else -> "${active.variant.label}, ${active.versionName ?: active.versionCode}"
        },
        R.drawable.ic_extension,
        detail =
            when {
                // Keep the same line height during loading.
                info == null -> ""
                active == null -> null
                active.module == null -> "System app"
                else -> "${active.module.type} module ${active.module.versionCode}"
            },
        loading = info == null,
        details =
            if (packages.isEmpty()) null
            else {
                { for (servicePackage in packages) NfcServiceDetails(servicePackage) }
            },
    )
}

@Composable
private fun NfcServiceDetails(servicePackage: NfcServicePackage) {
    DetailList(
        buildList {
            add("Package" to servicePackage.packageName)
            add(
                "Version" to
                    listOfNotNull(servicePackage.versionName, "(${servicePackage.versionCode})")
                        .joinToString(" "),
            )
            servicePackage.module?.let { module ->
                add("Module" to module.packageName)
                add("Type" to module.type)
                add("Module version" to module.versionCode)
                add("Updated" to if (module.updated) Support.YES else Support.NO)
            }
        },
    )
}

@Composable
private fun NfcControllerCard(info: NfcControllerInfo?) {
    val loading = info?.isComplete != true
    val model = info?.models?.joinToString("/")?.ifEmpty { null }
    val identity = listOfNotNull(info?.manufacturer?.label, model)
    DetailsCard(
        "NFC controller",
        when {
            loading -> "Checking"
            identity.isEmpty() -> "Unknown"
            else -> identity.joinToString(", ")
        },
        R.drawable.ic_nfc,
        detail = info?.firmwareVersion?.let { "Firmware $it" },
        loading = loading,
        details =
            if (loading || info.configurations.isEmpty()) null
            else {
                { NfcControllerDetails(info) }
            },
    )
}

@Composable
private fun NfcControllerDetails(info: NfcControllerInfo) {
    DetailList(
        listOf(
            "Manufacturer" to (info.manufacturer?.label ?: "Unknown"),
            "Model" to info.models.joinToString("/").ifEmpty { "Unknown" },
            "Firmware version" to (info.firmwareVersion ?: "Unknown"),
        ),
    )
    for (configuration in info.configurations) {
        Column {
            ConfigurationFile(
                configuration.path,
                configuration.content,
                subtitle =
                    configuration.firmwareFile?.let { "Firmware file $it" } ?: "No firmware file",
            )
        }
    }
}

@Composable
private fun SecureElementCard(info: SecureElementsInfo?) {
    val loading = info?.isComplete != true
    val elements =
        info?.instances.orEmpty().sortedBy {
            it.name.removePrefix("eSE").toIntOrNull() ?: Int.MAX_VALUE
        }
    val first = elements.firstOrNull { it.readerPresent == true }
    val integrated = info?.integratedHardware
    val hardware =
        listOfNotNull(
            (first?.hardwareVendor ?: integrated?.vendor)?.label,
            (first?.models ?: integrated?.models)?.joinToString("/")?.ifEmpty { null },
        )
    val software =
        listOfNotNull(
            first?.softwareVendor?.label,
            first?.softwareVersion ?: info?.reportedSoftwareVersion?.takeIf { first == null },
        )
    val additional = buildList {
        integrated?.let { add("Integrated in" to hardware.joinToString(", ")) }
        info?.reportedSoftwareVersion?.let { add("Reported SE software" to it) }
    }
    DetailsCard(
        "Secure Element",
        when {
            loading -> "Checking"
            info?.present == null && info?.declarationFailed == true -> "Unknown"
            info?.present != true -> "Not detected"
            hardware.isEmpty() -> "Present"
            else -> hardware.joinToString(", ")
        },
        R.drawable.ic_lock,
        detail =
            when {
                loading -> ""
                software.isEmpty() -> null
                else -> software.joinToString(", ")
            },
        loading = loading,
        details =
            if (loading || (elements.isEmpty() && additional.isEmpty())) null
            else {
                {
                    if (additional.isNotEmpty()) {
                        DetailList(additional)
                        if (elements.isNotEmpty()) HorizontalDivider()
                    }
                    elements.forEachIndexed { index, element ->
                        if (index > 0) HorizontalDivider()
                        SecureElementDetails(element)
                    }
                }
            },
    )
}

@Composable
private fun SecureElementDetails(element: SecureElementInfo) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            element.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        DetailList(
            buildList {
                add(
                    "OMAPI reader" to
                        when (element.readerPresent) {
                            true -> "Detected"
                            false -> "Not detected"
                            null -> "Unknown"
                        },
                )
                add("Hardware vendor" to (element.hardwareVendor?.label ?: "Unknown"))
                add("Model" to element.models.joinToString("/").ifEmpty { "Unknown" })
                add("Software vendor" to (element.softwareVendor?.label ?: "Unknown"))
                add("Software version" to (element.softwareVersion ?: "Unknown"))
                element.deviceNode?.let { add("Device node" to it) }
                if (element.atr == null) add("ATR" to "Unavailable")
            },
        )
        element.atr?.let { atr ->
            Text("ATR", style = MaterialTheme.typography.bodyMedium)
            SelectionContainer {
                Text(
                    atr.toHexString().uppercase(),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        for (configuration in element.configurations) {
            ConfigurationFile(configuration.path, configuration.content)
        }
    }
}

@Composable
private fun ConfigurationFile(path: String, content: ByteArray?, subtitle: String? = null) {
    var expanded by rememberSaveable(path) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Column(Modifier.weight(1f, fill = false)) {
            Text(path, style = MaterialTheme.typography.labelLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            if (expanded) "Hide configuration" else "Show configuration",
        )
    }
    if (expanded) {
        SelectionContainer {
            Text(
                content?.decodeToString() ?: "Not readable",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OsaifuKeitaiCard(device: DeviceInfo?) {
    val info = device?.osaifuKeitai
    val scheme = MaterialTheme.colorScheme
    val status = info?.status
    var showConfiguration by rememberSaveable { mutableStateOf(false) }
    val description =
        when (status) {
            null,
            OsaifuKeitaiStatus.CHECKING -> "Checking FeliCa configuration"
            OsaifuKeitaiStatus.NO_FELICA_CONFIGURATION ->
                "FeliCa configuration is missing from device firmware."
            OsaifuKeitaiStatus.NO_SECURE_ELEMENT ->
                "The Secure Element named in the FeliCa configuration was not detected."
            OsaifuKeitaiStatus.BLOCKED_MODEL_CODE ->
                "${device.build.manufacturer} ${device.build.model} model code ${device.modelCode} " +
                    "is not allowed to use Osaifu-Keitai."
            OsaifuKeitaiStatus.SUPPORTED_IN_JAPAN -> "Supported only while in Japan."
            OsaifuKeitaiStatus.SUPPORTED -> null
            OsaifuKeitaiStatus.UNKNOWN -> "Support could not be determined."
        }
    Card(
        Modifier.fillMaxWidth()
            .animateContentSize()
            .clip(MaterialTheme.shapes.extraLarge)
            .combinedClickable(
                enabled = info != null,
                onClick = { showConfiguration = true },
                onLongClick = { showConfiguration = true },
            ),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = scheme.secondaryContainer,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (status == null) LoadingIndicator(Modifier.size(32.dp))
                    else
                        Icon(
                            painterResource(R.drawable.ic_osaifu_keitai),
                            null,
                            Modifier.size(28.dp),
                        )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Osaifu-Keitai",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                )
                val chip =
                    when (status) {
                        null,
                        OsaifuKeitaiStatus.CHECKING,
                        OsaifuKeitaiStatus.UNKNOWN ->
                            scheme.surfaceContainerHighest to scheme.onSurfaceVariant
                        OsaifuKeitaiStatus.NO_FELICA_CONFIGURATION,
                        OsaifuKeitaiStatus.NO_SECURE_ELEMENT ->
                            scheme.errorContainer to scheme.onErrorContainer
                        OsaifuKeitaiStatus.BLOCKED_MODEL_CODE -> Color(0xFFE64A19) to Color.White
                        OsaifuKeitaiStatus.SUPPORTED_IN_JAPAN ->
                            Color(0xFF81C784) to Color(0xFF0D3B16)
                        OsaifuKeitaiStatus.SUPPORTED -> Color(0xFF188038) to Color.White
                    }
                Surface(
                    shape = AssistChipDefaults.shape,
                    color = chip.first,
                    contentColor = chip.second,
                ) {
                    Text(
                        status?.label ?: "Checking",
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            if (info != null) {
                IconButton(onClick = { showConfiguration = true }) {
                    Icon(Icons.Filled.Info, "Show Osaifu-Keitai configuration")
                }
            }
        }
    }
    if (showConfiguration && info != null) {
        AlertDialog(
            onDismissRequest = { showConfiguration = false },
            title = { Text("Osaifu-Keitai configuration") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CapabilityChip(
                            "Required configuration files present",
                            if (info.requiredConfigurationFilesPresent) Support.YES else Support.NO,
                        )
                        if (info.requiredSecureElement != null) {
                            CapabilityChip(
                                "Required Secure Element present",
                                when (info.requiredSecureElementPresent) {
                                    true -> Support.YES
                                    false -> Support.NO
                                    null -> Support.INCONCLUSIVE
                                },
                            )
                        }
                    }
                    for ((path, bytes) in info.configurationFiles) {
                        ConfigurationFile(path, bytes)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showConfiguration = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun BackendCard(
    report: BackendMeasurement,
    state: MeasurementState.Ready,
    build: BuildInfo,
    onRefresh: () -> Unit,
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val tee = report.backend == KeystoreBackend.TEE
    val shape = MaterialTheme.shapes.extraLarge
    Card(
        Modifier.fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Show ${report.backend.label} measurements",
                onLongClickLabel = "Show detailed measurements",
                onLongClick = { showDetails = true },
                onClick = { showDetails = true },
            ),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = scheme.secondaryContainer),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = MaterialTheme.shapes.large, color = scheme.secondary) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        ImageVector.vectorResource(
                            if (tee) R.drawable.ic_memory else R.drawable.ic_shield_lock,
                        ),
                        null,
                        Modifier.size(28.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    report.backend.label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                )
                val identity =
                    listOfNotNull(report.implementation, report.attestedVersionLabel)
                        .joinToString(" · ")
                if (identity.isNotEmpty())
                    Text(identity, style = MaterialTheme.typography.bodySmall)
                FlowRow(
                    Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CapabilityChip(
                        if (report.attestedIds.isNotEmpty()) "Attestation · ID" else "Attestation",
                        report.attestation,
                    )
                    for ((algorithm, result) in report.algorithms) {
                        if (
                            result.generation == Support.YES ||
                                result.rawImport.support == Support.YES ||
                                result.wrappedImport.support == Support.YES
                        ) {
                            CapabilityChip(algorithm.label, Support.YES)
                        } else {
                            CapabilityChip(algorithm.label, Support.NO)
                        }
                    }
                }
            }
            IconButton(onClick = { showDetails = true }) {
                Icon(Icons.Filled.Info, "Show ${report.backend.label} measurements")
            }
        }
    }
    if (showDetails) {
        AlertDialog(
            onDismissRequest = { showDetails = false },
            modifier = Modifier.semantics { paneTitle = report.backend.label },
            title = { Text(report.backend.label) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (state.refreshFailed == report.backend) {
                        Text("Couldn’t refresh measurements", color = scheme.error)
                    }
                    BackendDetails(report, build)
                    AlgorithmTable(report)
                }
            },
            confirmButton = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onRefresh, enabled = state.refreshing == null) {
                        Text(if (state.refreshing == report.backend) "Refreshing…" else "Refresh")
                    }
                    TextButton(onClick = { showDetails = false }) { Text("Close") }
                }
            },
        )
    }
}

@Composable
private fun BackendDetails(report: BackendMeasurement, build: BuildInfo) {
    val details =
        buildList<Pair<String, Any>> {
            if (report.backend == KeystoreBackend.STRONGBOX) {
                build.strongBoxManufacturer?.let { add("Manufacturer" to it) }
                build.strongBoxModel?.let { add("Model" to it) }
            }
            if (report.backend == KeystoreBackend.TEE)
                add("Implementation" to (report.implementation ?: "Unknown"))
            report.attestedVersionLabel?.let { add("Version" to it) }
            add("Key attestation" to report.attestation)
            add(
                "Device ID attestation" to
                    if (report.attestedIds.isNotEmpty()) Support.YES else Support.NO,
            )
            add(
                "Maximum simultaneous occupancy" to
                    (report.concurrentOccupancy?.toString() ?: "Unknown"),
            )
        }
    DetailList(details)
}

@Composable
private fun DetailList(details: List<Pair<String, Any>>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((label, value) in details) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (value is Support) SupportIcon(value)
                else Text(value.toString(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun AlgorithmTable(report: BackendMeasurement) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Algorithm",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            for (header in listOf("Gen", "Raw", "Wrap", "Enc", "Dec")) {
                Text(
                    header,
                    Modifier.width(44.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        HorizontalDivider()
        for ((algorithm, measurement) in report.algorithms) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    algorithm.label,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    softWrap = false,
                )
                MeasurementCell(measurement.generation, measurement.generationNanos)
                MeasurementCell(measurement.rawImport.result)
                MeasurementCell(measurement.wrappedImport.result)
                MeasurementCell(Support.YES, measurement.encryptionNanos)
                MeasurementCell(Support.YES, measurement.decryptionNanos)
            }
        }
    }
}

private val ImportMeasurement.result: Support
    get() = if (support == Support.YES && keyInfoError != null) Support.INCONCLUSIVE else support

@Composable
private fun MeasurementCell(support: Support, samples: List<Long>? = null) {
    Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
        when {
            support == Support.YES && samples == null -> SupportIcon(support)
            support == Support.YES && samples!!.isNotEmpty() ->
                Text(
                    millis(samples),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            support == Support.YES -> SupportIcon(Support.NO)
            else -> SupportIcon(support)
        }
    }
}

@Composable
private fun SupportIcon(support: Support) {
    val scheme = MaterialTheme.colorScheme
    when (support) {
        Support.YES ->
            Icon(Icons.Filled.Check, support.label, Modifier.size(18.dp), tint = scheme.primary)
        Support.NO ->
            Icon(Icons.Filled.Close, support.label, Modifier.size(18.dp), tint = scheme.error)
        Support.INCONCLUSIVE ->
            Box(
                Modifier.size(18.dp).semantics { contentDescription = support.label },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(12.dp).border(2.dp, scheme.tertiary, CircleShape))
            }
    }
}

private fun millis(samples: List<Long>): String {
    val value = samples.average() / 1_000_000.0
    return if (value < 10) "%.1f".format(value) else value.roundToLong().toString()
}

private val Support.label: String
    get() =
        when (this) {
            Support.YES -> "Yes"
            Support.NO -> "No"
            Support.INCONCLUSIVE -> "Inconclusive"
        }

@Composable
private fun CapabilityChip(label: String, support: Support) {
    val icon =
        when (support) {
            Support.YES -> Icons.Filled.Check
            Support.NO -> Icons.Filled.Close
            Support.INCONCLUSIVE -> Icons.Filled.Warning
        }
    val content = LocalContentColor.current
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = AssistChipDefaults.shape,
        color = if (support == Support.NO) scheme.errorContainer else content.copy(alpha = 0.08f),
        contentColor = if (support == Support.NO) scheme.onErrorContainer else content,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, support.label, Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}
