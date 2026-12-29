package dev.stringdeck

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceTypingTest {
    @Test fun spacesBetweenSentencesOnly() {
        assertEquals("Hello.", joined("", "Hello."))
        assertEquals(" Hello.", joined(".", "Hello."))
        assertEquals("Hello.", joined(" ", "Hello."))
        assertEquals("Hello.", joined("\n", "Hello."))
        assertEquals("hello", joined("(", "hello"))
        assertEquals("\nNext", joined("a", "\nNext"))
    }

    @Test fun passwordsAreNeverSpoken() {
        val text = InputType.TYPE_CLASS_TEXT
        assertNull(fieldKind(text or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0))
        assertNull(fieldKind(text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0))
        assertNull(fieldKind(text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0))
        assertNull(fieldKind(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0))
    }

    @Test fun knowsTheBox() {
        val text = InputType.TYPE_CLASS_TEXT
        assertEquals("text", fieldKind(text or InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_SEND))
        assertEquals("line", fieldKind(text, EditorInfo.IME_ACTION_DONE))
        assertEquals("search", fieldKind(text, EditorInfo.IME_ACTION_SEARCH))
        assertEquals("email", fieldKind(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0))
        assertEquals("url", fieldKind(text or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO))
        assertEquals("number", fieldKind(InputType.TYPE_CLASS_PHONE, 0))
    }
}
