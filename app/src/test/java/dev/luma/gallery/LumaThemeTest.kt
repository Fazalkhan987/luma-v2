package dev.luma.gallery

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LumaThemeTest {
    @Test fun appearanceRespectsSystemAndExplicitOverrides() {
        assertSame(LumaLight,lumaColors(0,false))
        assertSame(LumaDark,lumaColors(0,true))
        for (systemDark in listOf(true,false)) {
            assertSame(LumaLight,lumaColors(1,systemDark))
            assertSame(LumaDark,lumaColors(2,systemDark))
        }
    }

    private fun checkContrast(text: Color, background: Color) {
        val a = text.luminance()
        val b = background.luminance()
        val contrast = (maxOf(a,b)+.05f)/(minOf(a,b)+.05f)
        assertTrue("Contrast of $text on $background is $contrast",contrast >= 4.5f)
    }

    @Test fun controlsAndLabelsStayLegibleInBothModes() {
        for (scheme in listOf(LumaLight,LumaDark)) with(scheme) {
            checkContrast(onPrimary,primary)
            checkContrast(onPrimaryContainer,primaryContainer)
            checkContrast(onSecondary,secondary)
            checkContrast(onSecondaryContainer,secondaryContainer)
            checkContrast(primary,secondaryContainer)
            checkContrast(onTertiary,tertiary)
            checkContrast(onTertiaryContainer,tertiaryContainer)
            checkContrast(inversePrimary,inverseSurface)
            for (base in listOf(background,surface,surfaceContainer,surfaceContainerHigh,surfaceContainerHighest)) {
                checkContrast(primary,base)
                checkContrast(onSurface,base)
                checkContrast(onSurfaceVariant,base)
                checkContrast(warning,base)
            }
        }
        checkContrast(Mint,Color.Black)
        checkContrast(Color.White,Emerald)
    }
}
