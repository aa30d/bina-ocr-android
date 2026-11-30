package ir.bina.ocr.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import java.util.Locale

/**
 * In-app language.
 *
 * [SYSTEM] follows the device locale, so a Persian phone opens the app in Persian
 * without any setting. The app also mirrors its layout to RTL when Persian is on.
 */
enum class AppLanguage(val label: String, val nativeLabel: String) {
    SYSTEM("System language", "زبان سیستم"),
    ENGLISH("English", "English"),
    PERSIAN("Persian", "فارسی"),
    ;

    fun isPersian(systemLanguage: String = Locale.getDefault().language): Boolean = when (this) {
        PERSIAN -> true
        ENGLISH -> false
        SYSTEM -> systemLanguage == "fa"
    }
}

/** True when the UI should be Persian (and right-to-left). Set once per composition. */
val LocalPersian = compositionLocalOf { false }

/**
 * Picks the English or Persian text for the current language.
 *
 * Strings live at the call site instead of a resources file because almost all of
 * them take runtime parameters (counts, names, sizes), and this keeps the two
 * translations together in one place.
 */
@Composable
fun tr(en: String, fa: String): String = if (LocalPersian.current) fa else en

/** Non-composable variant, used by the view model when it builds messages. */
fun pick(persian: Boolean, en: String, fa: String): String = if (persian) fa else en
