package com.kormax.felicatool.device.hal

internal data object NxpHal : SecureElementHal("/vendor/etc/libese-nxp.conf") {
    private val terminal = Regex("eSE[0-9]+")

    override fun parse(path: String, content: ByteArray): SecureElementConfiguration? {
        // NXP_ESE_DEV_NODE applies only to NXP_SPI_SE_TERMINAL_NUM.
        val text = content.decodeToString()
        val name = value(text, "NXP_SPI_SE_TERMINAL_NUM")?.takeIf(terminal::matches) ?: return null
        val device = node(text, "NXP_ESE_DEV_NODE") ?: return null
        return SecureElementConfiguration(this, path, content, name, device)
    }
}
