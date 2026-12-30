package com.kormax.felicatool.device.android

import android.content.Context
import com.kormax.felicatool.BuildConfig
import com.kormax.felicatool.R

internal data class AppInfo(
    val name: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
) {
    companion object {
        fun of(context: Context): AppInfo =
            AppInfo(
                context.getString(R.string.app_name),
                context.packageName,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
            )
    }
}
