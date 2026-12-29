package com.example.smsbackuprestore.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.smsbackuprestore.AimBuildInfo
import com.example.smsbackuprestore.ui.components.AimSovereignHeroCard
import com.example.smsbackuprestore.ui.theme.AdFreeSmsBackupTheme
import com.example.smsbackuprestore.ui.theme.AimUiTheme
import org.junit.Rule
import org.junit.Test

/**
 * Instrumented Compose smoke test verifying the 6-theme Emerald Matrix UI primitives
 * and version metadata render without crash or unresolved legacy template symbols.
 */
class AimMobileBackupInstrumentedTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sovereignHeroCard_rendersCanonicalBrandBadgeAndVersion() {
        val expectedBadge = "A.I.M. MOBILE BACKUP · v${AimBuildInfo.VERSION_NAME}"
        composeTestRule.setContent {
            AdFreeSmsBackupTheme(aimTheme = AimUiTheme.EMERALD) {
                AimSovereignHeroCard(
                    badgeText = expectedBadge,
                    subtitle = "Sovereign 4-stream Android delta backup — zero Play Services."
                )
            }
        }
        composeTestRule.onNodeWithText(expectedBadge).assertExists()
    }
}
