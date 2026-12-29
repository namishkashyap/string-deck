package dev.stringdeck

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.stringdeck.data.VoiceLink
import dev.stringdeck.data.VoicePhase
import dev.stringdeck.data.VoicePrefs
import dev.stringdeck.ui.VoiceKeys
import dev.stringdeck.ui.VoiceKeysPanel
import dev.stringdeck.ui.theme.StringDeckTheme

/** What kind of box the person is typing in, as the PC wants to know it; null = a password, which is never spoken. */
internal fun fieldKind(inputType: Int, action: Int): String? {
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_NUMBER -> if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) null else "number"
        InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> "number"
        InputType.TYPE_CLASS_TEXT -> when (variation) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> null
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> "email"
            InputType.TYPE_TEXT_VARIATION_URI -> "url"
            else -> if (action == EditorInfo.IME_ACTION_SEARCH) "search" else if (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) "text" else "line"
        }
        else -> "text"
    }
}

/** The text as it goes in after what is already there: with a space between two sentences, and none where a line begins. */
internal fun joined(before: CharSequence?, text: String): String {
    val last = before?.lastOrNull() ?: return text
    return if (last.isWhitespace() || last in "([{\"'“‘/@#" || text.first() in "\n.,!?;:।") text else " $text"
}

/**
 * String Deck's voice keyboard, for any app on the phone: speak, and the PC writes it down as a clean sentence. It is a keyboard of its own, because
 * Android lets no app change what the microphone key of another keyboard does.
 */
class VoiceKeyboard : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner {
    private val life = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = life
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    private lateinit var prefs: VoicePrefs
    private lateinit var link: VoiceLink
    private val main = Handler(Looper.getMainLooper())
    private val hangUp = Runnable { link.close() }
    private var kind by mutableStateOf<String?>("text")
    /** What was written last, so that one tap takes it back. */
    private var last by mutableStateOf<String?>(null)
    private var begin = false

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        life.currentState = Lifecycle.State.CREATED
        prefs = VoicePrefs.of(this)
        link = VoiceLink(this, ::write)
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.let { it.setViewTreeLifecycleOwner(this); it.setViewTreeSavedStateRegistryOwner(this) }
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { StringDeckTheme { VoiceKeysPanel(link, prefs, kind == null, last != null, keys) } }
        }
    }

    override fun onEvaluateFullscreenMode() = false     // sideways, the app stays visible too

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        main.removeCallbacks(hangUp)
        kind = fieldKind(info.inputType, info.imeOptions and EditorInfo.IME_MASK_ACTION)
        if (kind == null) link.cancel()
        if (!restarting) last = null
        life.currentState = Lifecycle.State.RESUMED
        if (kind != null) {
            link.connect()
            begin = prefs.start && !restarting
            if (begin) startSoon(40)
        }
    }

    private fun startSoon(tries: Int) {     // as soon as the PC answers
        if (!begin || !isInputViewShown) return
        if (link.canStart && kind != null) { begin = false; link.start(prefs.wish(kind ?: "text")) } else if (tries > 0 && link.phase != VoicePhase.Problem) main.postDelayed({ startSoon(tries - 1) }, 100)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        begin = false
        link.cancel()       // the microphone is never on without the keyboard in view
        life.currentState = Lifecycle.State.STARTED
        main.removeCallbacks(hangUp)
        main.postDelayed(hangUp, 20_000)
    }

    override fun onDestroy() {
        main.removeCallbacks(hangUp)
        link.close()
        life.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private fun write(text: String) {
        val c = currentInputConnection ?: return
        val out = joined(c.getTextBeforeCursor(1, 0), text)
        c.commitText(out, 1)
        last = out
        if (prefs.back) leave()
    }

    private fun leave() {
        val gone = Build.VERSION.SDK_INT >= 28 && switchToPreviousInputMethod()
        if (!gone) (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    private val keys = object : VoiceKeys {
        override fun mic() {
            begin = false
            when (link.phase) {
                VoicePhase.Listening -> link.stop()
                VoicePhase.Writing -> {}
                VoicePhase.Problem -> if (link.canStart) link.start(prefs.wish(kind ?: "text")) else { link.again(); begin = true; startSoon(60) }
                else -> if (!link.start(prefs.wish(kind ?: "text"))) { begin = true; startSoon(60) }
            }
        }
        override fun cancel() = link.cancel()
        override fun undo() {
            val c = currentInputConnection ?: return
            last?.let { if (c.getTextBeforeCursor(it.length, 0)?.toString() == it) c.deleteSurroundingText(it.length, 0) }
            last = null
        }
        override fun back() {
            val c = currentInputConnection ?: return
            last = null
            if (c.getSelectedText(0).isNullOrEmpty()) c.deleteSurroundingTextInCodePoints(1, 0) else c.commitText("", 1)
        }
        override fun space() { last = null; currentInputConnection?.commitText(" ", 1) }
        override fun enter() { last = null; if (!sendDefaultEditorAction(true)) currentInputConnection?.commitText("\n", 1) }
        override fun leave() = this@VoiceKeyboard.leave()
        override fun settings() {
            requestHideSelf(0)
            startActivity(Intent(this@VoiceKeyboard, MainActivity::class.java).setAction("dev.stringdeck.VOICE").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
