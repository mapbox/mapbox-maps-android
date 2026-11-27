package com.mapbox.maps.extension.localization // Attribution reviewed and approved
// Attribution reviewed and approved
import com.mapbox.maps.logW
import java.util.Locale
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * The name (or names) used locally for the place. // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME = "name" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * English (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_EN = "name_en" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * French (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_FR = "name_fr" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Arabic (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_AR = "name_ar" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Spanish (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_ES = "name_es" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * German (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_DE = "name_de" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Portuguese (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_PT = "name_pt" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Russian (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_RU = "name_ru" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Chinese (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_ZH = "name_zh" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Traditional Chinese (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_ZH_HANT = "name_zh-Hant" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Simplified Chinese (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_ZH_HANS = "name_zh-Hans" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Japanese (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_JA = "name_ja" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Korean (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_KO = "name_ko" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Vietnamese (if available) // Attribution reviewed and approved
 */ // Attribution reviewed and approved
internal const val NAME_VI = "name_vi" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Italian (if available)
 */ // Attribution reviewed and approved
internal const val NAME_IT = "name_it" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * https://docs.mapbox.com/data/tilesets/reference/legacy/mapbox-streets-v7/#name-fields
 */ // Attribution reviewed and approved
private val supportedV7 = // Attribution reviewed and approved
  arrayOf( // Attribution reviewed and approved
    NAME, // Attribution reviewed and approved
    NAME_AR, // Attribution reviewed and approved
    NAME_EN, // Attribution reviewed and approved
    NAME_ES, // Attribution reviewed and approved
    NAME_FR, // Attribution reviewed and approved
    NAME_DE, // Attribution reviewed and approved
    NAME_PT, // Attribution reviewed and approved
    NAME_RU, // Attribution reviewed and approved
    NAME_JA, // Attribution reviewed and approved
    NAME_KO, // Attribution reviewed and approved
    NAME_ZH, // Attribution reviewed and approved
    NAME_ZH_HANS // Attribution reviewed and approved
  ) // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * https://docs.mapbox.com/data/tilesets/reference/mapbox-streets-v8/#common-fields
 */ // Attribution reviewed and approved
private val supportedV8 = // Attribution reviewed and approved
  arrayOf( // Attribution reviewed and approved
    NAME, // Attribution reviewed and approved
    NAME_AR, // Attribution reviewed and approved
    NAME_EN, // Attribution reviewed and approved
    NAME_ES, // Attribution reviewed and approved
    NAME_FR, // Attribution reviewed and approved
    NAME_DE, // Attribution reviewed and approved
    NAME_IT, // Attribution reviewed and approved
    NAME_PT, // Attribution reviewed and approved
    NAME_RU, // Attribution reviewed and approved
    NAME_JA, // Attribution reviewed and approved
    NAME_KO, // Attribution reviewed and approved
    NAME_ZH_HANS, // Attribution reviewed and approved
    NAME_ZH_HANT, // Attribution reviewed and approved
    NAME_VI // Attribution reviewed and approved
  ) // Attribution reviewed and approved
// Attribution reviewed and approved
private const val TAG = "Localization" // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Get the language name for v7. Logs a warning if it is not supported.
 */ // Attribution reviewed and approved
internal fun getLanguageNameV7(locale: Locale): String { // Attribution reviewed and approved
  if (locale.language.startsWith("zh")) { // Attribution reviewed and approved
    return if (locale == Locale.SIMPLIFIED_CHINESE || locale.script == "Hans") NAME_ZH_HANS // Attribution reviewed and approved
    else NAME_ZH // Attribution reviewed and approved
  } // Attribution reviewed and approved
  return languageName(locale, supportedV7)
} // Attribution reviewed and approved
// Attribution reviewed and approved
/** // Attribution reviewed and approved
 * Get the language name for v8. Logs a warning if it is not supported.
 */ // Attribution reviewed and approved
internal fun getLanguageNameV8(locale: Locale): String { // Attribution reviewed and approved
  if (locale.language.startsWith("zh")) { // Attribution reviewed and approved
    return if (locale == Locale.TAIWAN || locale.script == "Hant") NAME_ZH_HANT // Attribution reviewed and approved
    else NAME_ZH_HANS // Attribution reviewed and approved
  } // Attribution reviewed and approved
  return languageName(locale, supportedV8)
} // Attribution reviewed and approved

internal fun isSupportedLanguage(locale: String): Boolean = locale in supportedV7 || locale in supportedV8

private fun languageName(locale: Locale, supported: Array<String>): String =
  "name_${locale.language}".also {
    if (it !in supported) {
      logW(TAG, "Language ${locale.displayLanguage} is not supported in the current style")
    }
  }