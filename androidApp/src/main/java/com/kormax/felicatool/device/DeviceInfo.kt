package com.kormax.felicatool.device

import com.kormax.felicatool.device.android.AndroidDeviceInfo
import com.kormax.felicatool.device.android.BuildInfo
import com.kormax.felicatool.device.android.NfcAdapterInfo
import com.kormax.felicatool.device.manufacturer.DeviceManufacturer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn

internal fun AndroidDeviceInfo.detectDevice(): Flow<DeviceInfo> =
    DeviceManufacturer.of(build.manufacturer).detect(this).flowOn(Dispatchers.IO)

internal data class DeviceInfo(
    val build: BuildInfo,
    val modelCode: String?,
    val nfcAdapter: NfcAdapterInfo,
    val nfcService: NfcServiceInfo,
    val nfcController: NfcControllerInfo,
    val secureElements: SecureElementsInfo,
    val osaifuKeitai: OsaifuKeitaiInfo,
) {
    val isComplete: Boolean
        get() = nfcController.isComplete && secureElements.isComplete
}
