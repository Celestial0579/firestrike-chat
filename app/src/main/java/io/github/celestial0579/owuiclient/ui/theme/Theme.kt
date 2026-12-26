// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.theme

import android.content.res.Resources
import android.util.TypedValue
import androidx.annotation.DimenRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import io.github.celestial0579.owuiclient.R

/*
 * Brand theme. Every value comes from res/values/firestrike.xml, which is copied unchanged
 * from the firestrike-branding repository (see tools/branding/). Code names roles, never hex
 * values. Dynamic color (Material You) is intentionally not used: it would replace the brand.
 */

/**
 * Brand rule "Kanten bleiben Kanten" (branding repo docs/nutzung.md): radius 0 for buttons,
 * fields, cards and images; only tiles and app icons are rounded. [OwuiTheme] sets every
 * MaterialTheme.shapes slot to fs_radius (0), but several M3 components ignore those slots and
 * draw their own full-round default (Button, OutlinedButton, TextButton, FilledIconButton, ...).
 * Pass [BrandShapes.square] as `shape` to every component that takes one (buttons, FABs, chips,
 * text fields, cards, dialogs, bottom sheets), so the rule never depends on which theme slot a
 * component reads. Switch, RadioButton, Checkbox and progress indicators keep Material's form
 * (not covered by the rule). Plain IconButton (no container) has no shape parameter in this
 * Material version; only its press ripple is round.
 */
object BrandShapes {
    val square: Shape = RectangleShape
}

/** Brand roles of one theme (light or dark), named as in the branding repository. */
@Immutable
data class BrandColors(
    val grund: Color,
    val flaeche: Color,
    val flaecheTief: Color,
    val linie: Color,
    val text: Color,
    val textLeise: Color,
    val stahl: Color,
    val stahlTief: Color,
    val funke: Color,
    val glut: Color,
    val fokus: Color,
)

/** Brand spacing steps (fs_abstand_10 .. fs_abstand_70). */
@Immutable
data class BrandSpacing(
    val s10: Dp,
    val s20: Dp,
    val s30: Dp,
    val s40: Dp,
    val s50: Dp,
)

val LocalBrandColors = staticCompositionLocalOf<BrandColors> { error("OwuiTheme missing") }
val LocalBrandSpacing = staticCompositionLocalOf<BrandSpacing> { error("OwuiTheme missing") }

/** Shortcuts for composables: `Brand.colors.funke`, `Brand.spacing.s20`. */
object Brand {
    val colors: BrandColors
        @Composable get() = LocalBrandColors.current
    val spacing: BrandSpacing
        @Composable get() = LocalBrandSpacing.current
}

@Composable
private fun lightBrand() = BrandColors(
    grund = colorResource(R.color.fs_hell_grund),
    flaeche = colorResource(R.color.fs_hell_flaeche),
    flaecheTief = colorResource(R.color.fs_hell_flaeche_tief),
    linie = colorResource(R.color.fs_hell_linie),
    text = colorResource(R.color.fs_hell_text),
    textLeise = colorResource(R.color.fs_hell_text_leise),
    stahl = colorResource(R.color.fs_hell_stahl),
    stahlTief = colorResource(R.color.fs_hell_stahl_tief),
    funke = colorResource(R.color.fs_hell_funke),
    glut = colorResource(R.color.fs_hell_glut),
    fokus = colorResource(R.color.fs_hell_fokus),
)

@Composable
private fun darkBrand() = BrandColors(
    grund = colorResource(R.color.fs_dunkel_grund),
    flaeche = colorResource(R.color.fs_dunkel_flaeche),
    flaecheTief = colorResource(R.color.fs_dunkel_flaeche_tief),
    linie = colorResource(R.color.fs_dunkel_linie),
    text = colorResource(R.color.fs_dunkel_text),
    textLeise = colorResource(R.color.fs_dunkel_text_leise),
    stahl = colorResource(R.color.fs_dunkel_stahl),
    stahlTief = colorResource(R.color.fs_dunkel_stahl_tief),
    funke = colorResource(R.color.fs_dunkel_funke),
    glut = colorResource(R.color.fs_dunkel_glut),
    fokus = colorResource(R.color.fs_dunkel_fokus),
)

/**
 * Material roles from brand roles. Buttons: Stahl with text in Flaeche (a checked contrast
 * pair in both themes). The brand has no signal red, so errors use Glut. Outlines that bound
 * an input use Text leise, because Linie must never be the only border of a control.
 */
private fun scheme(b: BrandColors, dark: Boolean, inverseAccent: Color): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = b.stahl,
        onPrimary = b.flaeche,
        primaryContainer = b.flaecheTief,
        onPrimaryContainer = b.stahlTief,
        inversePrimary = inverseAccent,
        secondary = b.glut,
        onSecondary = b.flaeche,
        secondaryContainer = b.flaecheTief,
        onSecondaryContainer = b.text,
        tertiary = b.glut,
        onTertiary = b.flaeche,
        tertiaryContainer = b.flaecheTief,
        onTertiaryContainer = b.text,
        background = b.grund,
        onBackground = b.text,
        surface = b.grund,
        onSurface = b.text,
        surfaceVariant = b.flaecheTief,
        onSurfaceVariant = b.textLeise,
        surfaceTint = Color.Transparent,
        inverseSurface = b.stahlTief,
        inverseOnSurface = b.flaeche,
        error = b.glut,
        onError = b.flaeche,
        errorContainer = b.flaecheTief,
        onErrorContainer = b.glut,
        outline = b.textLeise,
        outlineVariant = b.linie,
        surfaceBright = b.flaeche,
        surfaceDim = b.flaecheTief,
        surfaceContainerLowest = b.flaeche,
        surfaceContainerLow = b.flaeche,
        surfaceContainer = b.flaeche,
        surfaceContainerHigh = b.flaecheTief,
        surfaceContainerHighest = b.flaecheTief,
    )
}

/** A dimension resource in sp, as written in firestrike.xml (fs_groesse_*). */
private fun Resources.spOf(@DimenRes id: Int): TextUnit {
    val v = TypedValue()
    getValue(id, v, true)
    check(v.type == TypedValue.TYPE_DIMENSION && v.complexUnit == TypedValue.COMPLEX_UNIT_SP) {
        "brand size must be in sp"
    }
    return TypedValue.complexToFloat(v.data).sp
}

private fun family(name: String): FontFamily = when (name) {
    "serif" -> FontFamily.Serif
    "monospace" -> FontFamily.Monospace
    else -> FontFamily.SansSerif
}

/** Brand type: system fonts only, Serif for headings, Sans for text and controls. */
private fun Resources.brandTypography(): Typography {
    val serif = family(getString(R.string.fs_schrift_serif))
    val sans = family(getString(R.string.fs_schrift_sans))
    val heading = FontWeight(getInteger(R.integer.fs_staerke_ueberschrift))
    val lhHeading = ResourcesCompat.getFloat(this, R.dimen.fs_zeilenhoehe_ueberschrift)
    val lhText = ResourcesCompat.getFloat(this, R.dimen.fs_zeilenhoehe_text)
    val klein = spOf(R.dimen.fs_groesse_klein)
    val normal = spOf(R.dimen.fs_groesse_normal)
    val gross = spOf(R.dimen.fs_groesse_gross)
    val sehrGross = spOf(R.dimen.fs_groesse_sehr_gross)
    val titel = spOf(R.dimen.fs_groesse_titel)

    fun head(size: TextUnit) = TextStyle(fontFamily = serif, fontWeight = heading, fontSize = size, lineHeight = size * lhHeading)
    fun text(size: TextUnit) = TextStyle(fontFamily = sans, fontSize = size, lineHeight = size * lhText)
    val d = Typography()
    return Typography(
        displayLarge = head(titel),
        displayMedium = head(titel),
        displaySmall = head(sehrGross),
        headlineLarge = head(sehrGross),
        headlineMedium = head(gross),
        headlineSmall = head(gross),
        titleLarge = head(gross),
        titleMedium = text(normal).copy(fontWeight = FontWeight.Medium),
        titleSmall = text(klein).copy(fontWeight = FontWeight.Medium),
        bodyLarge = text(normal),
        bodyMedium = text(klein),
        // The brand has no step below "klein"; small print keeps Material's sizes in Sans.
        bodySmall = d.bodySmall.copy(fontFamily = sans),
        labelLarge = d.labelLarge.copy(fontFamily = sans, fontSize = klein),
        labelMedium = d.labelMedium.copy(fontFamily = sans),
        labelSmall = d.labelSmall.copy(fontFamily = sans),
    )
}

/** Mono family for code, from the brand (fs_schrift_mono). */
@Composable
fun brandMono(): FontFamily {
    val res = LocalResources.current
    return remember(res) { family(res.getString(R.string.fs_schrift_mono)) }
}

/** Brand theme: light by default, dark follows the device. No dynamic color. */
@Composable
fun OwuiTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val light = lightBrand()
    val night = darkBrand()
    val brand = if (dark) night else light
    // Inverse surfaces (snackbars) take the other theme's accent so it stays readable.
    val colors = scheme(brand, dark, inverseAccent = if (dark) light.glut else night.funke)
    val res = LocalResources.current
    val typography = remember(res) { res.brandTypography() }
    val corner = RoundedCornerShape(dimensionResource(R.dimen.fs_radius))
    val shapes = Shapes(
        extraSmall = corner,
        small = corner,
        medium = corner,
        large = corner,
        extraLarge = corner,
    )
    val spacing = BrandSpacing(
        s10 = dimensionResource(R.dimen.fs_abstand_10),
        s20 = dimensionResource(R.dimen.fs_abstand_20),
        s30 = dimensionResource(R.dimen.fs_abstand_30),
        s40 = dimensionResource(R.dimen.fs_abstand_40),
        s50 = dimensionResource(R.dimen.fs_abstand_50),
    )
    CompositionLocalProvider(
        LocalBrandColors provides brand,
        LocalBrandSpacing provides spacing,
    ) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
    }
}
