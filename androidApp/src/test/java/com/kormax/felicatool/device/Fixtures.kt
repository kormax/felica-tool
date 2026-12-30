package com.kormax.felicatool.device

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.kormax.felicatool.device.android.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking

private val FIRMWARE_KEYS = listOf("STNFC_FW_BIN_NAME", "NXP_FW_NAME", "FW_FILE_NAME")

internal const val SAMSUNG_FIRMWARE = "nfc.fw.ver"
internal const val SAMSUNG_SECURE_ELEMENT = "nfc.product.support.ese"
internal const val SAMSUNG_SECURE_ELEMENT_SOFTWARE = "ro.security.ese.cosname"

internal fun buildInfo(manufacturer: String = "Sony", model: String = "", sku: String = "") =
    BuildInfo(
        manufacturer = manufacturer,
        brand = manufacturer,
        model = model,
        device = "",
        product = "",
        sku = sku,
        odmSku = "",
        socManufacturer = "",
        socModel = "",
        strongBoxManufacturer = null,
        strongBoxModel = null,
        androidVersion = "17",
        apiLevel = 37,
        apiLevelMinor = 0,
        securityPatch = "",
    )

internal fun nfcConfiguration(firmwareFile: String?, name: String = "libnfc-hal-st.conf") =
    NfcControllerConfiguration(
        "/vendor/etc/$name",
        firmwareFile
            ?.let { file -> FIRMWARE_KEYS.joinToString("\n") { "$it=\"$file\"" } }
            ?.encodeToByteArray(),
    )

internal fun nfcControllerInfo(configurations: List<NfcControllerConfiguration>) =
    deviceInfo(configurations = configurations).nfcController

internal fun deviceInfo(
    manufacturer: String = "Sony",
    properties: Map<String, String> = emptyMap(),
    configurations: List<NfcControllerConfiguration> = emptyList(),
    secureElementAccessible: Boolean = true,
    atr: String? = null,
    felicaConfiguration: String? = null,
): DeviceInfo {
    val reader = SecureElementReader("eSE1", atr?.hexToByteArray())
    val android =
        fakeAndroid(
            buildInfo(manufacturer),
            properties,
            configurations,
            secureElementAccessible,
            felicaConfiguration,
            flowOf(OmapiInfo.Available(listOf(reader))),
        )
    return runBlocking { android.detectDevice().last() }
}

internal fun fakeAndroid(
    build: BuildInfo = buildInfo(),
    properties: Map<String, String> = emptyMap(),
    configurations: List<NfcControllerConfiguration> = emptyList(),
    eseDeclared: Boolean = true,
    felicaConfiguration: String? = null,
    states: Flow<OmapiInfo> = flowOf(OmapiInfo.Unavailable),
    extraFiles: Map<String, ByteArray?> = emptyMap(),
): AndroidDeviceInfo {
    val contents = buildMap {
        putAll(extraFiles)
        configurations.forEachIndexed { index, file ->
            val path = if (file.path in this) "${file.path}_$index" else file.path
            put(path, file.content)
        }
        if (felicaConfiguration != null)
            put("/vendor/etc/felica/common.cfg", felicaConfiguration.encodeToByteArray())
    }
    return object : AndroidDeviceInfo {
        override val build = build
        override val app = AppInfo("Test", "test", "1", 1)
        override val nfcAdapter = NfcAdapterInfo(null, null, null, null, null, null, null)
        override val omapi = if (eseDeclared) states else flow { error("Unexpected OMAPI query") }

        override fun hasFeature(name: String) =
            name == PackageManager.FEATURE_SE_OMAPI_ESE && eseDeclared

        override suspend fun readProperties(names: Collection<String>) = properties.filterKeys {
            it in names
        }

        override val files =
            object : FileSystem {
                override fun list(directory: String) =
                    contents.keys
                        .filter { it.substringBeforeLast('/') == directory }
                        .map { it.substringAfterLast('/') }

                override fun isFile(path: String) = path in contents

                override fun read(path: String) = contents[path]
            }

        override val packages =
            object : Packages {
                override fun ofSystemUser(name: String) = emptyList<PackageInfo>()

                override fun apex(packageName: String): PackageInfo? = null

                override fun isModule(packageName: String) = false
            }
    }
}
