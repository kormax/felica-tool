package com.kormax.felicatool.device.manufacturer

import android.content.pm.PackageManager
import com.kormax.felicatool.device.DeviceInfo
import com.kormax.felicatool.device.NfcService
import com.kormax.felicatool.device.NfcServiceInfo
import com.kormax.felicatool.device.OsaifuKeitai
import com.kormax.felicatool.device.OsaifuKeitaiInfo
import com.kormax.felicatool.device.SecureElement
import com.kormax.felicatool.device.SecureElementsInfo
import com.kormax.felicatool.device.android.AndroidDeviceInfo
import com.kormax.felicatool.device.android.BuildInfo
import com.kormax.felicatool.device.android.NfcAdapterInfo
import com.kormax.felicatool.device.android.OmapiInfo
import com.kormax.felicatool.device.android.Packages
import com.kormax.felicatool.device.android.omapiStates
import com.kormax.felicatool.device.android.readOrNull
import com.kormax.felicatool.device.hal.SecureElementConfiguration
import com.kormax.felicatool.device.hal.SecureElementHal
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

internal sealed class DeviceManufacturer {
    open fun detect(info: AndroidDeviceInfo): Flow<DeviceInfo> = flow {
        val code = modelCode(info.build)
        val adapter = readOrNull { info.nfcAdapter } ?: NfcAdapterInfo.Unknown
        val values = readOrNull {
            info.readProperties(properties)
        }
            .orEmpty()
        val eseDeclared = readOrNull { info.hasFeature(PackageManager.FEATURE_SE_OMAPI_ESE) }
        val service = detectNfcService(info.packages)
        val halConfigurations =
            if (eseDeclared == true) SecureElementHal.read(info.files) else emptyList()
        val files = OsaifuKeitai.configurationFiles(info.files)
        val configuration = OsaifuKeitai.configuration(files)
        val states = if (eseDeclared == true) info.omapiStates() else flowOf(OmapiInfo.Unavailable)
        states.collect { omapi ->
            val secureElements = detectSecureElements(values, eseDeclared, halConfigurations, omapi)
            emit(
                DeviceInfo(
                    build = info.build,
                    modelCode = code,
                    nfcAdapter = adapter,
                    nfcService = service,
                    secureElements = secureElements,
                    osaifuKeitai =
                        detectOsaifuKeitai(info.build, files, configuration, secureElements),
                ),
            )
        }
    }

    protected open fun detectNfcService(packages: Packages): NfcServiceInfo =
        NfcService.detect(packages)

    protected open fun detectSecureElements(
        properties: Map<String, String>,
        eseDeclared: Boolean?,
        configurations: List<SecureElementConfiguration>,
        omapi: OmapiInfo,
    ): SecureElementsInfo =
        SecureElementsInfo(
            present = eseDeclared?.takeIf { it },
            declarationFailed = eseDeclared == null,
            readersAvailable = omapi is OmapiInfo.Available,
            instances = SecureElement.detect(omapi, configurations),
            isComplete = omapi != OmapiInfo.Loading,
        )

    protected open fun detectOsaifuKeitai(
        build: BuildInfo,
        files: Map<String, ByteArray?>,
        configuration: Map<String, String>?,
        secureElements: SecureElementsInfo,
    ): OsaifuKeitaiInfo = OsaifuKeitai.detect(files, configuration, secureElements)

    open fun modelCode(build: BuildInfo): String? = null

    open val properties: List<String>
        get() = emptyList()

    data object Other : DeviceManufacturer()

    companion object {
        fun of(name: String): DeviceManufacturer =
            when (name.lowercase(Locale.ROOT)) {
                "google" -> Google
                "samsung" -> Samsung
                else -> Other
            }
    }
}
