package com.smartfilemaster.pro

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.model.ThemeMode
import com.smartfilemaster.pro.ui.components.AllFilesAccessDisclosureDialog
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import com.smartfilemaster.pro.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AllFilesDisclosureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = "ar")
    fun `arabic disclosure dialog explains local usage and routes continue vs not now`() {
        AppLanguage.select(context, AppLanguage.ARABIC)
        val ar = AppLanguage.localizedContext(context)
        var continued = 0
        var dismissed = 0

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides ar,
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                SmartFileMasterTheme(themeMode = ThemeMode.LIGHT) {
                    AllFilesAccessDisclosureDialog(
                        onDismiss = { dismissed++ },
                        onContinue = { continued++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("all_files_disclosure_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(ar.getString(R.string.all_files_disclosure_title)).assertIsDisplayed()
        composeRule.onNodeWithText(ar.getString(R.string.all_files_disclosure_body)).assertIsDisplayed()

        composeRule.onNodeWithTag("all_files_disclosure_not_now_button").performClick()
        assertEquals(1, dismissed)
        assertEquals(0, continued)

        composeRule.onNodeWithTag("all_files_disclosure_continue_button").performClick()
        assertEquals(1, continued)
    }

    @Test
    @Config(qualifiers = "en")
    fun `english disclosure dialog explains local usage and routes continue vs not now`() {
        AppLanguage.select(context, AppLanguage.ENGLISH)
        val en = AppLanguage.localizedContext(context)
        var continued = 0
        var dismissed = 0

        composeRule.setContent {
            CompositionLocalProvider(
                LocalContext provides en,
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                SmartFileMasterTheme(themeMode = ThemeMode.DARK) {
                    AllFilesAccessDisclosureDialog(
                        onDismiss = { dismissed++ },
                        onContinue = { continued++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("all_files_disclosure_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(en.getString(R.string.all_files_disclosure_title)).assertIsDisplayed()
        composeRule.onNodeWithText(en.getString(R.string.all_files_disclosure_body)).assertIsDisplayed()

        composeRule.onNodeWithTag("all_files_disclosure_not_now_button").performClick()
        assertEquals(1, dismissed)
        assertEquals(0, continued)

        composeRule.onNodeWithTag("all_files_disclosure_continue_button").performClick()
        assertEquals(1, continued)
    }

    @Test
    fun `app startup does not open all files access system settings automatically`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val started = shadowOf(activity).nextStartedActivity
        assertNull(
            "Startup must not open All Files Access settings without user action",
            started?.action?.takeIf {
                it == Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION ||
                    it == Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
            },
        )
        controller.pause().stop().destroy()
    }
}
