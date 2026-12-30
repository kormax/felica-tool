package com.kormax.felicatool.device.android

import android.os.Build

internal data class BuildInfo(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val product: String,
    val sku: String,
    val odmSku: String,
    val socManufacturer: String,
    val socModel: String,
    /** Null before Android 17. */
    val strongBoxManufacturer: String?,
    /** Null before Android 17. */
    val strongBoxModel: String?,
    val androidVersion: String,
    val apiLevel: Int,
    /** Null before Android 16. */
    val apiLevelMinor: Int?,
    val securityPatch: String,
) {
    companion object {
        val current: BuildInfo by lazy {
            val strongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
            BuildInfo(
                manufacturer = Build.MANUFACTURER,
                brand = Build.BRAND,
                model = Build.MODEL,
                device = Build.DEVICE,
                product = Build.PRODUCT,
                sku = Build.SKU,
                odmSku = Build.ODM_SKU,
                socManufacturer = Build.SOC_MANUFACTURER,
                socModel = Build.SOC_MODEL,
                strongBoxManufacturer = if (strongBox) Build.STRONGBOX_MANUFACTURER else null,
                strongBoxModel = if (strongBox) Build.STRONGBOX_MODEL else null,
                androidVersion = Build.VERSION.RELEASE,
                apiLevel = Build.VERSION.SDK_INT,
                apiLevelMinor =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA)
                        Build.getMinorSdkVersion(Build.VERSION.SDK_INT_FULL)
                    else null,
                securityPatch = Build.VERSION.SECURITY_PATCH,
            )
        }
    }
}
