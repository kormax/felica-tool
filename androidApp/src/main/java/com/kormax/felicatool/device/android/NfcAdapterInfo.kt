package com.kormax.felicatool.device.android

import android.content.Context
import android.nfc.NfcAdapter
import android.os.Build

/** A null feature value means support is unknown. */
internal data class NfcAdapterInfo(
    val secureNfc: Boolean?,
    val readerOption: Boolean?,
    val observeMode: Boolean?,
    val tagIntentAppPreference: Boolean?,
    val powerSavingMode: Boolean?,
    val exitFrames: Boolean?,
    val readerModeAnnotation: Boolean?,
) {
    companion object {
        val Unknown = NfcAdapterInfo(null, null, null, null, null, null, null)

        fun of(context: Context): NfcAdapterInfo {
            val adapter = NfcAdapter.getDefaultAdapter(context)
            val android15 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
            val android16 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
            val android16Qpr2 =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                    Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
            val android17 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
            return NfcAdapterInfo(
                secureNfc = adapter.query { isSecureNfcSupported },
                readerOption = if (android15) adapter.query { isReaderOptionSupported } else null,
                observeMode = if (android15) adapter.query { isObserveModeSupported } else null,
                tagIntentAppPreference =
                    if (android16) adapter.query { isTagIntentAppPreferenceSupported } else null,
                powerSavingMode =
                    if (android16Qpr2) adapter.query { isPowerSavingModeSupported } else null,
                exitFrames = if (android16Qpr2) adapter.query { isExitFramesSupported } else null,
                readerModeAnnotation =
                    if (android17) adapter.query { isReaderModeAnnotationSupported } else null,
            )
        }

        private inline fun NfcAdapter?.query(feature: NfcAdapter.() -> Boolean): Boolean? =
            this?.let { runCatching { it.feature() }.getOrNull() }
    }
}
