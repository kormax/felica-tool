package com.kormax.felicatool.device.manufacturer

import com.kormax.felicatool.device.DeviceInfo
import com.kormax.felicatool.device.OsaifuKeitai
import com.kormax.felicatool.device.OsaifuKeitaiInfo
import com.kormax.felicatool.device.android.AndroidDeviceInfo
import com.kormax.felicatool.device.android.BuildInfo
import com.kormax.felicatool.device.android.NfcAdapterInfo
import com.kormax.felicatool.device.android.readOrNull
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

internal sealed class DeviceManufacturer {
    open fun detect(info: AndroidDeviceInfo): Flow<DeviceInfo> = flow {
        val code = modelCode(info.build)
        val adapter = readOrNull { info.nfcAdapter } ?: NfcAdapterInfo.Unknown
        val files = OsaifuKeitai.configurationFiles(info.files)
        val configuration = OsaifuKeitai.configuration(files)
        emit(
            DeviceInfo(
                build = info.build,
                modelCode = code,
                nfcAdapter = adapter,
                osaifuKeitai = detectOsaifuKeitai(info.build, files, configuration),
            ),
        )
    }

    protected open fun detectOsaifuKeitai(
        build: BuildInfo,
        files: Map<String, ByteArray?>,
        configuration: Map<String, String>?,
    ): OsaifuKeitaiInfo = OsaifuKeitai.detect(files, configuration)

    open fun modelCode(build: BuildInfo): String? = null

    data object Other : DeviceManufacturer()

    companion object {
        fun of(name: String): DeviceManufacturer =
            when (name.lowercase(Locale.ROOT)) {
                "google" -> Google
                else -> Other
            }
    }
}
