// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import io.github.celestial0579.owuiclient.ui.chat.MessageContent
import io.github.celestial0579.owuiclient.ui.theme.OwuiTheme
import io.github.celestial0579.storeshots.StoreShots
import io.github.celestial0579.storeshots.isPaparazziVerifying
import org.junit.Assume
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.model.Statement

/**
 * Review shots (not for the store) of inline source references: small muted chips, grouped
 * neighbours, references in a list and at line ends; light and dark, font scale 1.0 / 1.3 / 2.0,
 * 360 dp and 320 dp wide. Written to build/reports/paparazzi/debug/store/review-citations-*.png;
 * runs in the store screenshot step (class name matches its filter).
 */
@RunWith(Parameterized::class)
class StoreScreenshotsTestCitations(private val variant: Variant) {

    enum class Variant(val tag: String, val night: NightMode, val fontScale: Float, val widthDp: Int) {
        DARK_100_360("dark-100-360dp", NightMode.NIGHT, 1.0f, 360),
        LIGHT_100_360("light-100-360dp", NightMode.NOTNIGHT, 1.0f, 360),
        DARK_130_320("dark-130-320dp", NightMode.NIGHT, 1.3f, 320),
        LIGHT_130_320("light-130-320dp", NightMode.NOTNIGHT, 1.3f, 320),
        DARK_200_320("dark-200-320dp", NightMode.NIGHT, 2.0f, 320),
        ;

        override fun toString(): String = tag
    }

    private val widthPx = variant.widthDp * 3
    private val heightPx = 1500

    private val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = widthPx,
            screenHeight = heightPx,
            xdpi = 480,
            ydpi = 480,
            density = Density.XXHIGH,
            orientation = ScreenOrientation.PORTRAIT,
            nightMode = variant.night,
            fontScale = variant.fontScale,
            locale = "de",
        ),
        snapshotHandler = StoreShots("review-citations-" + variant.tag, widthPx, heightPx),
        useDeviceResolution = true,
    )

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SkipOnRenderFailureReview()).around(paparazzi)

    @Test
    fun s9_citations() {
        paparazzi.snapshot {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                OwuiTheme {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                        Column(Modifier.padding(16.dp)) {
                            MessageContent(CONTENT, citations = setOf(1, 2, 3, 12))
                        }
                    }
                }
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun variants(): List<Variant> = Variant.entries

        private val CONTENT = listOf(
            "Die Zugspitze ist mit 2962 m der höchste Berg Deutschlands [1][1][2]. Sie liegt im " +
                "Wettersteingebirge an der Grenze zu Österreich [3], und ihr Gipfel ist mit drei Bahnen " +
                "erreichbar [2, 3].",
            "",
            "- Gipfelbahn: seit 2017 in Betrieb [1]",
            "- Zahnradbahn ab Garmisch [12]",
            "- [3] Tiroler Zugspitzbahn auf der Seite Österreichs",
            "",
            "Am Ende einer langen Zeile, die genau hier umbrechen könnte, steht die Quelle [12]",
        ).joinToString("\n")
    }
}

/** Like the store shots: a layoutlib render failure is a skipped test, not a failed build. */
private class SkipOnRenderFailureReview : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } catch (e: AssumptionViolatedException) {
                throw e
            } catch (e: Throwable) {
                if (isPaparazziVerifying()) throw e
                System.err.println("Review screenshot " + description.displayName + " was not rendered:")
                e.printStackTrace()
                Assume.assumeNoException("review screenshot not rendered", e)
            }
        }
    }
}
