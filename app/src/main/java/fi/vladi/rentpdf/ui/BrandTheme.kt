package fi.vladi.rentpdf.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** RentPDF's separate ruby identity. Condition and comparison colors remain semantic. */
internal fun rentPdfColors(dark:Boolean):ColorScheme=if(dark) darkColorScheme(
    primary=Color(0xFFFF9EAE),onPrimary=Color(0xFF4E1024),
    primaryContainer=Color(0xFF721D35),onPrimaryContainer=Color(0xFFFFD9DF),
    secondary=Color(0xFFFFBCC6),onSecondary=Color(0xFF4A1A2B),
    secondaryContainer=Color(0xFF583144),onSecondaryContainer=Color(0xFFFFD9E1),
    tertiary=Color(0xFFEF5261),onTertiary=Color(0xFF20050C),
    tertiaryContainer=Color(0xFF802B40),onTertiaryContainer=Color(0xFFFFDCE0),
    background=Color(0xFF1B1016),onBackground=Color(0xFFFFEFF0),
    surface=Color(0xFF271922),onSurface=Color(0xFFFFEFF0),
    surfaceVariant=Color(0xFF422D38),onSurfaceVariant=Color(0xFFDCC5CE),
    surfaceTint=Color(0xFFFF9EAE),outline=Color(0xFFA9919D),outlineVariant=Color(0xFF57404C),
    surfaceDim=Color(0xFF1B1016),surfaceBright=Color(0xFF422D38),
    surfaceContainerLowest=Color(0xFF170D13),surfaceContainerLow=Color(0xFF23151D),
    surfaceContainer=Color(0xFF2C1B24),surfaceContainerHigh=Color(0xFF35232D),
    surfaceContainerHighest=Color(0xFF422D38),
    inverseSurface=Color(0xFFFFEFF0),inverseOnSurface=Color(0xFF37222C),inversePrimary=Color(0xFFB51F40)
) else lightColorScheme(
    primary=Color(0xFFB51F40),onPrimary=Color.White,
    primaryContainer=Color(0xFFFFD9DF),onPrimaryContainer=Color(0xFF721D35),
    secondary=Color(0xFF721D35),onSecondary=Color.White,
    secondaryContainer=Color(0xFFF9E0E2),onSecondaryContainer=Color(0xFF4E192A),
    tertiary=Color(0xFFEF5261),onTertiary=Color(0xFF310B17),
    tertiaryContainer=Color(0xFFFFDCE0),onTertiaryContainer=Color(0xFF721D35),
    background=Color(0xFFFFF1E9),onBackground=Color(0xFF302128),
    surface=Color.White,onSurface=Color(0xFF302128),
    surfaceVariant=Color(0xFFF6E5E5),onSurfaceVariant=Color(0xFF634A54),
    surfaceTint=Color(0xFFB51F40),outline=Color(0xFF927780),outlineVariant=Color(0xFFE0CCD1),
    surfaceDim=Color(0xFFF0DDDA),surfaceBright=Color(0xFFFFFBF9),
    surfaceContainerLowest=Color.White,surfaceContainerLow=Color(0xFFFFF8F5),
    surfaceContainer=Color(0xFFFFF5F1),surfaceContainerHigh=Color(0xFFF8E9E7),
    surfaceContainerHighest=Color(0xFFF1DEDF),
    inverseSurface=Color(0xFF37222C),inverseOnSurface=Color(0xFFFFEFF0),inversePrimary=Color(0xFFFF9EAE)
)
