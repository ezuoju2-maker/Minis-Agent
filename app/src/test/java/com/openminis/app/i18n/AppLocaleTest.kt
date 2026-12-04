package com.openminis.app.i18n

import android.content.Context
import com.openminis.app.ui.settings.KEY_LANGUAGE
import com.openminis.app.ui.settings.PREF_APPEARANCE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rCN")
class AppLocaleTest {

    private val context: Context
        get() = org.robolectric.RuntimeEnvironment.getApplication()

    private fun prefs() = context.getSharedPreferences(PREF_APPEARANCE, Context.MODE_PRIVATE)

    @Before
    fun reset() {
        prefs().edit().clear().commit()
    }

    @Test
    fun chineseSystemWithoutChoiceResolvesToSimplifiedChinese() {
        assertFalse(AppLocale.hasExplicitChoice(context))
        assertEquals("zh", AppLocale.systemPick(context))
        assertEquals("zh", AppLocale.resolve(context))
    }

    @Test
    fun ensureAppliedStoresTheSystemPickOnFirstRun() {
        AppLocale.ensureApplied(context)
        assertEquals("zh", prefs().getString(KEY_LANGUAGE, null))
        assertEquals("zh", AppLocale.resolve(context))
        assertFalse(AppLocale.hasExplicitChoice(context))
    }

    @Test
    fun explicitChoiceWins() {
        AppLocale.ensureApplied(context)
        AppLocale.apply(context, "en")
        assertTrue(AppLocale.hasExplicitChoice(context))
        assertEquals("en", AppLocale.resolve(context))
    }

    @Test
    fun followSystemIsRepresentedByAnEmptyString() {
        AppLocale.apply(context, "")
        assertTrue("an explicit choice of follow-system is still a choice", AppLocale.hasExplicitChoice(context))
        assertEquals("", prefs().getString(KEY_LANGUAGE, null))
        assertEquals("resolve falls back to what the system asks for", AppLocale.systemPick(context), AppLocale.resolve(context))
    }

    @Test
    fun ensureAppliedDoesNotOverrideAnExplicitChoice() {
        AppLocale.apply(context, "ja")
        AppLocale.ensureApplied(context)
        assertEquals("ja", AppLocale.resolve(context))
    }
}
