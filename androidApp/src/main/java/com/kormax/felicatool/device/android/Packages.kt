package com.kormax.felicatool.device.android

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Process

internal interface Packages {
    fun ofSystemUser(name: String): List<PackageInfo>

    fun apex(packageName: String): PackageInfo?

    fun isModule(packageName: String): Boolean
}

internal class AndroidPackages(private val packageManager: PackageManager) : Packages {
    private val byUser = mutableMapOf<String, List<PackageInfo>>()
    private val apexes = mutableMapOf<String, PackageInfo?>()
    private val modules: Set<String> by lazy {
        packageManager.getInstalledModules(0).mapNotNull { it.packageName }.toSet()
    }

    /** Packages with the given Linux UID name in the current Android profile. */
    @Synchronized
    override fun ofSystemUser(name: String): List<PackageInfo> =
        byUser.getOrPut(name) {
            val uid = Process.myUid() / UIDS_PER_USER * UIDS_PER_USER + Process.getUidForName(name)
            packageManager.getPackagesForUid(uid).orEmpty().mapNotNull { info(it, flags = 0) }
        }

    @Synchronized
    override fun apex(packageName: String): PackageInfo? {
        if (packageName !in apexes)
            apexes[packageName] = info(packageName, PackageManager.MATCH_APEX)
        return apexes[packageName]
    }

    override fun isModule(packageName: String): Boolean = packageName in modules

    private fun info(packageName: String, flags: Int): PackageInfo? =
        try {
            packageManager.getPackageInfo(packageName, flags)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private companion object {
        const val UIDS_PER_USER = 100_000
    }
}
