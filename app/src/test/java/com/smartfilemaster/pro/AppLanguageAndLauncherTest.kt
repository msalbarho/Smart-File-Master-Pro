package com.smartfilemaster.pro

import android.content.Context
import android.graphics.drawable.AdaptiveIconDrawable
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.smartfilemaster.pro.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLanguageAndLauncherTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = "en")
    fun `language choice survives context creation and changes layout direction`() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.current(context))
        AppLanguage.select(context, AppLanguage.ARABIC)
        val arabic = AppLanguage.localizedContext(context)
        assertEquals(View.LAYOUT_DIRECTION_RTL, arabic.resources.configuration.layoutDirection)
        assertEquals("لغة التطبيق", arabic.getString(R.string.setting_language))

        AppLanguage.select(arabic, AppLanguage.ENGLISH)
        val english = AppLanguage.localizedContext(context)
        assertEquals(View.LAYOUT_DIRECTION_LTR, english.resources.configuration.layoutDirection)
        assertEquals("App language", english.getString(R.string.setting_language))
    }

    @Test
    fun `both launcher entries provide adaptive and themed layers`() {
        for (id in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val icon = context.getDrawable(id)
            assertTrue(icon is AdaptiveIconDrawable)
            icon as AdaptiveIconDrawable
            assertNotNull(icon.foreground)
            assertNotNull(icon.background)
            assertNotNull(icon.monochrome)
        }
    }
}
