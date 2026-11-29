package com.rachelenglish.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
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
    bodyLarge = TextStyle(fontFamily = AcademyLessonFont, fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = AcademyLessonFont, fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = AcademyLessonFont, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = AcademyDashboardFont, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = AcademyDashboardFont, fontSize = 11.sp, lineHeight = 16.sp),
)

@Composable
fun AcademyTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) darkColorScheme(
            primary = Color(0xFFA6D7BA),
            onPrimary = Color(0xFF103A29),
            primaryContainer = Color(0xFF234E3A),
            onPrimaryContainer = Color(0xFFD1EEDB),
            secondary = Color(0xFFB7CCBE),
            onSecondary = Color(0xFF23382D),
            secondaryContainer = Color(0xFF2F4439),
            onSecondaryContainer = Color(0xFFD3E8D9),
            tertiary = AcademyAccent,
            onTertiary = AcademyGreen,
            background = Color(0xFF101713),
            onBackground = Color(0xFFE1E8E1),
            surface = Color(0xFF151E18),
            onSurface = Color(0xFFE1E8E1),
            surfaceVariant = Color(0xFF26342B),
            onSurfaceVariant = Color(0xFFBDCABD),
            surfaceContainerLowest = Color(0xFF0B120E),
            surfaceContainerLow = Color(0xFF19231C),
            surfaceContainer = Color(0xFF1D2821),
            surfaceContainerHigh = Color(0xFF28332C),
            surfaceContainerHighest = Color(0xFF333E37),
            outline = Color(0xFF8C9D8F),
            outlineVariant = Color(0xFF415247),
        ) else lightColorScheme(
            primary = AcademyGreen,
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE7F5E3),
            onPrimaryContainer = AcademyGreen,
            secondary = AcademyGreen,
            secondaryContainer = Color(0xFFDCF1D3),
            onSecondaryContainer = AcademyGreen,
            tertiary = AcademyAccent,
            onTertiary = AcademyGreen,
            background = Color(0xFFF4F7F4),
            onBackground = AcademySlate,
            surface = Color.White,
            onSurface = AcademySlate,
            surfaceVariant = Color(0xFFEAF0EB),
            onSurfaceVariant = Color(0xFF5D6469),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF1F5F1),
            surfaceContainer = Color(0xFFEBF1EC),
            surfaceContainerHigh = Color(0xFFE4ECE5),
            surfaceContainerHighest = Color(0xFFDDE6DF),
            outline = Color(0xFF718477),
            outlineVariant = Color(0xFFDDE3DF),
        ),
        typography = academyTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(24.dp),
        ),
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
