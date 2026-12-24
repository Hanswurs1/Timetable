package ru.school.timetable.service

import java.util.Locale

private val AGGRESSIVE_OEM_BRANDS = setOf(
    "oppo",
    "realme",
    "oneplus",
    "xiaomi",
    "redmi",
    "poco",
    "vivo",
    "iqoo",
    "huawei",
    "honor",
)

/**
 * Чистое определение агрессивной OEM-прошивки по Build.MANUFACTURER/BRAND:
 * у части устройств бренд (Redmi/Poco/iQOO) отличается от производителя
 * (Xiaomi/Vivo), поэтому проверяем оба поля.
 */
internal fun isAggressiveOemBrand(manufacturer: String?, brand: String?): Boolean {
    val normalizedManufacturer = manufacturer.orEmpty().lowercase(Locale.ROOT)
    val normalizedBrand = brand.orEmpty().lowercase(Locale.ROOT)
    return normalizedManufacturer in AGGRESSIVE_OEM_BRANDS ||
        normalizedBrand in AGGRESSIVE_OEM_BRANDS
}
