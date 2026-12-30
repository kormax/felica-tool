package com.kormax.felicatool.device.hal

private const val PRIMARY = "/vendor/etc/libse-gto-hal.conf"
private const val SECONDARY = "/vendor/etc/libse-gto-hal2.conf"

internal data object ThalesHal : SecureElementHal(PRIMARY, SECONDARY) {
    override fun parse(path: String, content: ByteArray): SecureElementConfiguration? {
        val name = if (path == PRIMARY) "eSE1" else "eSE2"
        val device = node(content.decodeToString(), "GTO_DEV") ?: return null
        return SecureElementConfiguration(this, path, content, name, device)
    }
}
