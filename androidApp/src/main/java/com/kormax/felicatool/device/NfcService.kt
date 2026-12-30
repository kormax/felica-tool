package com.kormax.felicatool.device

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Build
import com.kormax.felicatool.device.android.Packages

internal enum class NfcServiceVariant(val label: String) {
    GOOGLE("Google"),
    SAMSUNG("Samsung"),
    DEFAULT("Default"),
    OTHER("Other");

    companion object {
        fun of(packageName: String): NfcServiceVariant =
            when {
                packageName.startsWith("com.google.") -> GOOGLE
                packageName.startsWith("com.samsung.") -> SAMSUNG
                packageName == "com.android.nfc" -> DEFAULT
                else -> OTHER
            }
    }
}

/** NFC service APEX. */
internal data class NfcModule(
    val packageName: String,
    val versionCode: Long,
    /** Listed by PackageManager.getInstalledModules. */
    val mainline: Boolean,
    /** Value of FLAG_UPDATED_SYSTEM_APP for the APEX. */
    val updated: Boolean,
) {
    val type: String
        get() = if (mainline) "Mainline" else "System"
}

internal data class NfcServicePackage(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
    val persistent: Boolean,
    /** Null if no APEX was identified. */
    val module: NfcModule?,
) {
    val variant: NfcServiceVariant
        get() = NfcServiceVariant.of(packageName)
}

internal data class NfcServiceInfo(val packages: List<NfcServicePackage>) {
    /** The only persistent package, or the only package if none are persistent. */
    val active: NfcServicePackage?
        get() = packages.singleOrNull { it.persistent } ?: packages.singleOrNull()
}

internal object NfcService {
    private const val NFC_USER = "nfc"

    fun detect(packages: Packages): NfcServiceInfo =
        NfcServiceInfo(runCatching { servicePackages(packages) }.getOrDefault(emptyList()))

    private fun servicePackages(packages: Packages): List<NfcServicePackage> =
        packages
            .ofSystemUser(NFC_USER)
            .filter { it.applicationInfo?.enabled == true }
            .map { it.toServicePackage(packages) }

    private fun PackageInfo.toServicePackage(packages: Packages) =
        NfcServicePackage(
            packageName = packageName,
            versionName = versionName,
            versionCode = longVersionCode,
            persistent = hasFlag(ApplicationInfo.FLAG_PERSISTENT),
            module =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM)
                    runCatching { apexPackageName?.let { module(packages, it) } }.getOrNull()
                else null,
        )

    private fun module(packages: Packages, packageName: String): NfcModule? =
        packages.apex(packageName)?.let { info ->
            NfcModule(
                packageName = packageName,
                versionCode = info.longVersionCode,
                mainline = packages.isModule(packageName),
                updated = info.hasFlag(ApplicationInfo.FLAG_UPDATED_SYSTEM_APP),
            )
        }

    private fun PackageInfo.hasFlag(flag: Int) = (applicationInfo?.flags ?: 0) and flag != 0
}
