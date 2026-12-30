package com.kormax.felicatool.device.manufacturer

import com.kormax.felicatool.device.OsaifuKeitaiInfo
import com.kormax.felicatool.device.OsaifuKeitaiStatus
import com.kormax.felicatool.device.SecureElementsInfo
import com.kormax.felicatool.device.android.BuildInfo
import java.util.Locale

internal data object Google : DeviceManufacturer() {
    private const val LOCATION_CHECK_KEY = "00000014"

    override fun modelCode(build: BuildInfo): String? =
        listOf(build.sku, build.odmSku).firstOrNull {
            it.isNotBlank() && !it.equals("unknown", true)
        }

    override fun detectOsaifuKeitai(
        build: BuildInfo,
        files: Map<String, ByteArray?>,
        configuration: Map<String, String>?,
        secureElements: SecureElementsInfo,
    ): OsaifuKeitaiInfo {
        val base = super.detectOsaifuKeitai(build, files, configuration, secureElements)
        val status = base.status
        if (
            status == OsaifuKeitaiStatus.NO_SECURE_ELEMENT ||
                !build.model.startsWith("Pixel", true) ||
                LOCATION_CHECK_KEY !in configuration.orEmpty()
        )
            return base

        val restricted =
            when (modelCode(build)?.uppercase(Locale.ROOT)) {
                in supported -> status
                in supportedWhenInJapan ->
                    if (status == OsaifuKeitaiStatus.SUPPORTED)
                        OsaifuKeitaiStatus.SUPPORTED_IN_JAPAN
                    else status
                null -> OsaifuKeitaiStatus.UNKNOWN
                else -> OsaifuKeitaiStatus.BLOCKED_MODEL_CODE
            }
        return base.copy(status = restricted)
    }

    // SKU lists from the Pixel 9a beta build of com.google.android.pixelnfc (version code 37).
    // Source APK SHA-256: d1512d6bffc5c9b7d0110825febffec9cc9e0f47f8fe513bc0a2195b1f90da7f.

    // DeviceInfoContentProvider.isDeviceJapanSku: accepted regardless of location.
    private val supported =
        setOf(
            "G020N",
            "G020Q",
            "G025H",
            "G025M",
            "G03Z5",
            "G0B96",
            "G0CEX",
            "G0F3Y",
            "G1B60",
            "G1KAW",
            "G1TL8",
            "G1XJ6",
            "G25QD",
            "G3Y12",
            "G4S1M",
            "G4TSL",
            "G576D",
            "G5MWM",
            "G5NZ6",
            "G82U8",
            "G8AK3",
            "G9W5D",
            "GB17L",
            "GBDU9",
            "GBZ4S",
            "GC15S",
            "GC3G8",
            "GE9DP",
            "GER5L",
            "GF5KQ",
            "GFE4J",
            "GFW3R",
            "GG3HH",
            "GGE4J",
            "GHH4K",
            "GKXK3",
            "GL066",
            "GM2SN",
            "GM66V",
            "GM7CV",
            "GN4F5",
            "GPQ72",
            "GPTD4",
            "GQ57S",
            "GQF4C",
            "GR1YH",
            "GRY0E",
            "GRZ2N",
            "GST61",
            "GV0BP",
            "GV9X7",
            "GWSQ2",
            "GWVK6",
            "GYPW4",
            "GZPF0",
        )

    // DeviceInfoContentProvider.isROWSku: accepted only when country detection returns Japan.
    private val supportedWhenInJapan =
        setOf(
            "G07CG",
            "G4D5D",
            "G4HCD",
            "GM45K",
            "GNK3C",
            "GQ05X",
            "GUJ0N",
            "GZDQ6",
            "GZT2M",
        )
}
