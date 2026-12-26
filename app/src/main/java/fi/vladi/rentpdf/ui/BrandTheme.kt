package fi.vladi.rentpdf.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Deep teal, paper ivory and warm natural accents from the supplied home/document artwork.
 *  Condition and comparison colors remain semantic. */
internal fun rentPdfColors(dark:Boolean):ColorScheme=if(dark) darkColorScheme(
    primary=Color(0xFF82D6DA),onPrimary=Color(0xFF07343B),
    primaryContainer=Color(0xFF12565D),onPrimaryContainer=Color(0xFFBAF0EE),
    secondary=Color(0xFFA8CDCD),onSecondary=Color(0xFF183B3E),
    secondaryContainer=Color(0xFF29494B),onSecondaryContainer=Color(0xFFD8EDEC),
    tertiary=Color(0xFFE0C698),onTertiary=Color(0xFF3F321B),
    tertiaryContainer=Color(0xFF58462B),onTertiaryContainer=Color(0xFFF9E8C8),
    background=Color(0xFF101D20),onBackground=Color(0xFFF1F5F2),
    surface=Color(0xFF18272A),onSurface=Color(0xFFF1F5F2),
    surfaceVariant=Color(0xFF2E4244),onSurfaceVariant=Color(0xFFC6D5D0),
    surfaceTint=Color(0xFF82D6DA),outline=Color(0xFF97AEAC),outlineVariant=Color(0xFF48605F),
    surfaceDim=Color(0xFF101D20),surfaceBright=Color(0xFF314648),
    surfaceContainerLowest=Color(0xFF0D181B),surfaceContainerLow=Color(0xFF142326),
    surfaceContainer=Color(0xFF1B2C2F),surfaceContainerHigh=Color(0xFF24373A),
    surfaceContainerHighest=Color(0xFF2B3E40),
    inverseSurface=Color(0xFFF1F5F2),inverseOnSurface=Color(0xFF233537),inversePrimary=Color(0xFF086B73)
) else lightColorScheme(
    primary=Color(0xFF086B73),onPrimary=Color.White,
    primaryContainer=Color(0xFFD4EEEC),onPrimaryContainer=Color(0xFF073F46),
    secondary=Color(0xFF073F46),onSecondary=Color.White,
    secondaryContainer=Color(0xFFDFEBE8),onSecondaryContainer=Color(0xFF193C3E),
    tertiary=Color(0xFF795E35),onTertiary=Color.White,
    tertiaryContainer=Color(0xFFF4E7CE),onTertiaryContainer=Color(0xFF49371B),
    background=Color(0xFFF8F5EF),onBackground=Color(0xFF253439),
    surface=Color.White,onSurface=Color(0xFF253439),
    surfaceVariant=Color(0xFFEAF0ED),onSurfaceVariant=Color(0xFF455A59),
    surfaceTint=Color(0xFF086B73),outline=Color(0xFF758A87),outlineVariant=Color(0xFFCDDAD6),
    surfaceDim=Color(0xFFE9EDE7),surfaceBright=Color.White,
    surfaceContainerLowest=Color.White,surfaceContainerLow=Color(0xFFFCFCFA),
    surfaceContainer=Color(0xFFF7F9F6),surfaceContainerHigh=Color(0xFFF1F5F1),
    surfaceContainerHighest=Color(0xFFEDF2EF),
    inverseSurface=Color(0xFF233537),inverseOnSurface=Color(0xFFF1F5F2),inversePrimary=Color(0xFF82D6DA)
)
