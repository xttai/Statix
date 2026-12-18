package game.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {
    @Test fun followsSystemByDefault() {
        assertEquals("zh-CN", resolveLanguage("", "zh"))
        assertEquals("en", resolveLanguage("system", "en"))
        assertEquals("en", resolveLanguage("system", "fr"))
    }

    @Test fun manualSelectionOverridesSystem() {
        assertEquals("zh-CN", resolveLanguage("zh-CN", "en"))
        assertEquals("en", resolveLanguage("en", "zh"))
    }
}
