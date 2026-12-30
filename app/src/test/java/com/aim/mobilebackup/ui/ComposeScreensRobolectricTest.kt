package com.aim.mobilebackup.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.aim.mobilebackup.AimBuildInfo
import com.aim.mobilebackup.data.crypto.AndroidKeystoreSecretCipher
import com.aim.mobilebackup.data.crypto.AtRestSecretCodec
import com.aim.mobilebackup.data.crypto.JvmAesGcmSecretCipher
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.state.SyncConfigStore
import com.aim.mobilebackup.testutil.FakeHandsetTelephonyProvider
import com.aim.mobilebackup.ui.screens.DashboardScreen
import com.aim.mobilebackup.ui.screens.RestoreScreen
import com.aim.mobilebackup.ui.screens.SettingsScreen
import com.aim.mobilebackup.ui.theme.AimMobileBackupTheme
import com.aim.mobilebackup.ui.theme.AimUiTheme
import com.aim.mobilebackup.ui.theme.LocalMatrixScramblePulse
import com.aim.mobilebackup.ui.theme.LocalMatrixScrambleTick
import com.aim.mobilebackup.ui.viewmodel.BackupViewModel
import com.aim.mobilebackup.ui.viewmodel.RestoreViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Headless Compose UI boundary suite executing on a narrow `360dp` mobile viewport
 * (`w360dp-h780dp-xhdpi`) across all 6 canonical `aim-grammar` themes to enforce zero crashes
 * and zero single-line button/tab/wordmark text-wrapping regressions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class ComposeScreensRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(SyncConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        File(app.filesDir, SyncConfigStore.STATE_DIR_NAME).deleteRecursively()

        AndroidKeystoreSecretCipher.setTestCodecOverride(
            AtRestSecretCodec(JvmAesGcmSecretCipher.generateEphemeral())
        )
        FakeHandsetTelephonyProvider.install(tempFolder.newFolder("compose_ui_blobs"))

        // Configure valid deviceId with offline/unconfigured URL so RestoreViewModel init stays local
        SyncConfigStore(app).saveConfig(
            DeltaSyncConfig(
                serverUrl = "",
                authToken = "",
                deviceId = "dev-phone",
                includeTalkerAudio = false
            )
        )
    }

    @After
    fun tearDown() {
        AndroidKeystoreSecretCipher.setTestCodecOverride(null)
    }

    private fun SemanticsNodeInteraction.assertSingleLineNoWrap(labelForFailure: String) {
        assertIsDisplayed()
        val results = mutableListOf<TextLayoutResult>()
        val node = fetchSemanticsNode()
        val action = node.config.getOrElseNullable(SemanticsActions.GetTextLayoutResult) { null }
        action?.action?.invoke(results)
        assertTrue("Expected TextLayoutResult for '$labelForFailure'", results.isNotEmpty())
        assertEquals(
            "Zero-Wrap UI violation on 360dp viewport for '$labelForFailure' (rendered across ${results[0].lineCount} lines)",
            1,
            results[0].lineCount
        )
    }

    @Test
    fun dashboardScreen_rendersAcrossAllSixCanonicalThemesAt360dpWithoutTextWrap() {
        var activeTheme by mutableStateOf(AimUiTheme.EMERALD)
        val viewModel = BackupViewModel(app)

        composeTestRule.setContent {
            AimMobileBackupTheme(aimTheme = activeTheme) {
                CompositionLocalProvider(
                    LocalMatrixScramblePulse provides {},
                    LocalMatrixScrambleTick provides 0
                ) {
                    DashboardScreen(
                        onNavigateToSettings = {},
                        onNavigateToHistory = {},
                        onNavigateToRestore = {},
                        viewModel = viewModel
                    )
                }
            }
        }

        for (theme in AimUiTheme.entries) {
            activeTheme = theme
            composeTestRule.mainClock.advanceTimeBy(1_200L)
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("A.I.M. MOBILE BACKUP")
                .assertSingleLineNoWrap("Dashboard TopAppBar Wordmark ($theme)")
            composeTestRule.onNodeWithText("4-STREAM DELTA SHIPPER · v${AimBuildInfo.VERSION_NAME}")
                .assertSingleLineNoWrap("Dashboard Version Subtitle ($theme)")
        }
    }

    @Test
    fun restoreScreen_rendersAt360dpWithSingleLineHeaderAndControls() {
        val viewModel = RestoreViewModel(app)

        composeTestRule.setContent {
            AimMobileBackupTheme(aimTheme = AimUiTheme.EMERALD) {
                CompositionLocalProvider(
                    LocalMatrixScramblePulse provides {},
                    LocalMatrixScrambleTick provides 0
                ) {
                    RestoreScreen(
                        onNavigateBack = {},
                        viewModel = viewModel
                    )
                }
            }
        }

        composeTestRule.mainClock.advanceTimeBy(1_200L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("SOVEREIGN RESTORE ENGINE")
            .assertSingleLineNoWrap("Restore TopAppBar Wordmark")
        composeTestRule.onNodeWithText("SERVER & CLOUD PULL · DUPLICATE-SAFE · v${AimBuildInfo.VERSION_NAME}")
            .assertSingleLineNoWrap("Restore Version Subtitle")
    }

    @Test
    fun settingsScreen_switchesAllFourTabsAt360dpWithSingleLineTabLabels() {
        composeTestRule.setContent {
            AimMobileBackupTheme(aimTheme = AimUiTheme.CYBER) {
                CompositionLocalProvider(
                    LocalMatrixScramblePulse provides {},
                    LocalMatrixScrambleTick provides 0
                ) {
                    SettingsScreen(
                        currentTheme = AimUiTheme.CYBER,
                        onThemeChanged = {},
                        onNavigateBack = {},
                        onNavigateToHistory = {},
                        onNavigateToGuide = {},
                        onNavigateToRestore = {}
                    )
                }
            }
        }

        composeTestRule.mainClock.advanceTimeBy(1_200L)
        composeTestRule.waitForIdle()

        val tabLabels = listOf("Receiver", "Streams", "Schedule", "System")
        for (tab in tabLabels) {
            composeTestRule.onNodeWithText(tab).assertSingleLineNoWrap("Settings Tab '$tab'")
            composeTestRule.onNodeWithText(tab).performClick()
            composeTestRule.mainClock.advanceTimeBy(800L)
            composeTestRule.waitForIdle()
        }
    }
}
