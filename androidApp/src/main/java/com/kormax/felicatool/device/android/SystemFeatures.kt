package com.kormax.felicatool.device.android

import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap

internal class SystemFeatures(private val packageManager: PackageManager) {
    private val declared = ConcurrentHashMap<String, Boolean>()

    fun has(name: String): Boolean =
        declared.getOrPut(name) { packageManager.hasSystemFeature(name) }
}
