package com.shadow.ascend.domain

enum class Oem(val label: String) {
    SAMSUNG("Samsung"),
    XIAOMI("Xiaomi / Redmi / POCO"),
    ONEPLUS("OnePlus"),
    OPPO("Oppo / Realme"),
    HUAWEI("Huawei / Honor"),
    PIXEL("Google Pixel"),
    OTHER("Other"),
}

object OemDetector {
    fun detect(manufacturer: String?, brand: String?): Oem {
        val m = "${manufacturer.orEmpty()} ${brand.orEmpty()}".lowercase()
        return when {
            "samsung" in m -> Oem.SAMSUNG
            "xiaomi" in m || "redmi" in m || "poco" in m -> Oem.XIAOMI
            "oneplus" in m -> Oem.ONEPLUS
            "oppo" in m || "realme" in m -> Oem.OPPO
            "huawei" in m || "honor" in m -> Oem.HUAWEI
            "google" in m -> Oem.PIXEL
            else -> Oem.OTHER
        }
    }
}
