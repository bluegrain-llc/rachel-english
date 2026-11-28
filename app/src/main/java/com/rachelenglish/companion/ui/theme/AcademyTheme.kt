package com.rachelenglish.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.rachelenglish.companion.R

val AcademyGreen = Color(0xFF0E3327)
val AcademyAccent = Color(0xFF71D343)
val AcademySlate = Color(0xFF36394D)
val CurriculumBackground = Color(0xFFF2F3F5)
val AcademyDashboardFont = FontFamily(
    Font(R.font.montserrat_regular, FontWeight.Normal),
    Font(R.font.montserrat_semibold, FontWeight.SemiBold),
)
val AcademyLessonFont = FontFamily(
    Font(R.font.source_sans_regular, FontWeight.Normal),
    Font(R.font.source_sans_semibold, FontWeight.SemiBold),
)

private val academyTypography = Typography(
    headlineLarge = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 25.sp, lineHeight = 33.sp),
    headlineSmall = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 29.sp),
    titleLarge = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp),
    titleSmall = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = AcademyDashboardFont, fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = AcademyDashboardFont, fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = AcademyDashboardFont, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = AcademyDashboardFont, fontSize = 11.sp, lineHeight = 16.sp),
)

@Composable
fun AcademyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = AcademyGreen,
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE7F5E3),
            onPrimaryContainer = AcademyGreen,
            secondary = AcademyGreen,
            secondaryContainer = Color(0xFFDCF1D3),
            onSecondaryContainer = AcademyGreen,
            tertiary = AcademyAccent,
            onTertiary = AcademyGreen,
            background = Color.White,
            onBackground = AcademySlate,
            surface = Color.White,
            onSurface = AcademySlate,
            surfaceVariant = CurriculumBackground,
            onSurfaceVariant = Color(0xFF5D6469),
            outline = Color(0xFFADB7B1),
            outlineVariant = Color(0xFFDDE3DF),
        ),
        typography = academyTypography,
        content = content,
    )
}

/** The website's lesson player uses Source Sans rather than the dashboard's Montserrat. */
@Composable
fun AcademyLessonTheme(content: @Composable () -> Unit) {
    val current = MaterialTheme.typography
    MaterialTheme(
        typography = current.copy(
            displayLarge = current.displayLarge.copy(fontFamily = AcademyLessonFont),
            displayMedium = current.displayMedium.copy(fontFamily = AcademyLessonFont),
            displaySmall = current.displaySmall.copy(fontFamily = AcademyLessonFont),
            headlineLarge = current.headlineLarge.copy(fontFamily = AcademyLessonFont),
            headlineMedium = current.headlineMedium.copy(fontFamily = AcademyLessonFont),
            headlineSmall = current.headlineSmall.copy(fontFamily = AcademyLessonFont),
            titleLarge = current.titleLarge.copy(fontFamily = AcademyLessonFont),
            titleMedium = current.titleMedium.copy(fontFamily = AcademyLessonFont),
            titleSmall = current.titleSmall.copy(fontFamily = AcademyLessonFont),
            bodyLarge = current.bodyLarge.copy(fontFamily = AcademyLessonFont),
            bodyMedium = current.bodyMedium.copy(fontFamily = AcademyLessonFont),
            bodySmall = current.bodySmall.copy(fontFamily = AcademyLessonFont),
            labelLarge = current.labelLarge.copy(fontFamily = AcademyLessonFont),
            labelMedium = current.labelMedium.copy(fontFamily = AcademyLessonFont),
            labelSmall = current.labelSmall.copy(fontFamily = AcademyLessonFont),
        ),
        content = content,
    )
}
