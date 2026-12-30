package com.kormax.felicatool.device.controller

internal data object SamsungController :
    NfcControllerManufacturer(
        label = "Samsung",
        configurationName = "sec",
        firmwareKey = "FW_FILE_NAME",
        firmwareFilePattern = Regex("^(?:sec_)?([a-z0-9]+)_firmware"),
        modelPattern = Regex("S3[A-Z0-9]+"),
    )
