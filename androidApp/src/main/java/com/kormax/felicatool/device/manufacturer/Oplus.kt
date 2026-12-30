package com.kormax.felicatool.device.manufacturer

/** OnePlus, OPPO and realme. */
internal data object Oplus : DeviceManufacturer() {
    private const val NFC_CONTROLLER_PROPERTY = "persist.sys.nfc.chip_name"

    override val properties = listOf(NFC_CONTROLLER_PROPERTY)

    override fun nfcControllerName(properties: Map<String, String>): String? =
        properties[NFC_CONTROLLER_PROPERTY] ?: super.nfcControllerName(properties)
}
