package com.tunemate.app.ui.theme

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Manrope through the Google Fonts downloadable-font provider. The provider's certificate is read
 * from the installed Google Play services package, and only when that package is a SYSTEM app (the
 * same trust rule emoji2 uses), so no certificate array has to be bundled. Without Play services,
 * or before the font is downloaded, text falls back to the system sans serif; sizes and line
 * heights are fixed, so layouts do not change.
 */
object Manrope {
    @Volatile
    var family: FontFamily = FontFamily.SansSerif
        private set

    /**
     * Sacramento, a thin monoline script like the Home reference ("What Will You Listen Today?"),
     * for the Home phrases only. Bundled in res/font (SIL OFL 1.1, see licenses/Sacramento-OFL.txt)
     * so it shows at once, offline and without Play services.
     */
    val script: FontFamily = FontFamily(androidx.compose.ui.text.font.Font(com.tunemate.app.R.font.sacramento_regular))

    private const val AUTHORITY = "com.google.android.gms.fonts"
    private const val PACKAGE = "com.google.android.gms"

    fun init(context: Context) {
        val certs = systemProviderCerts(context) ?: return
        val provider = GoogleFont.Provider(AUTHORITY, PACKAGE, listOf(certs))
        val font = GoogleFont("Manrope")
        family = FontFamily(
            listOf(300, 400, 500, 600, 700, 800).map { w -> Font(googleFont = font, fontProvider = provider, weight = FontWeight(w)) }
        )
    }

    @Suppress("DEPRECATION")
    private fun systemProviderCerts(context: Context): List<ByteArray>? = try {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES)
        }
        val system = (info.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0
        if (!system) null
        else {
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners
            } else {
                info.signatures
            }
            signatures?.map { it.toByteArray() }?.takeIf { it.isNotEmpty() }
        }
    } catch (_: Exception) {
        null
    }
}

/** Type scale (DESIGN_SYSTEM.md §3). */
fun tuneTypography(family: FontFamily = Manrope.family): Typography = Typography(
    displaySmall = TextStyle(fontFamily = family, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.02).em),
    headlineMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.01).em),
    headlineSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.01).em),
    titleLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.01.em),
    labelMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.01.em),
    labelSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.06.em),
)

/** Big light numerals (Record timer, Insights). Use with fontFeatureSettings "tnum". */
val NumeralStyle: TextStyle
    get() = TextStyle(
        fontFamily = Manrope.family, fontWeight = FontWeight.Light, fontSize = 48.sp, lineHeight = 52.sp,
        letterSpacing = (-0.02).em, fontFeatureSettings = "tnum",
    )
