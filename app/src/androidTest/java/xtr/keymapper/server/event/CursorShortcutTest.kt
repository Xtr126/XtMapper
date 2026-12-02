package xtr.keymapper.server.event

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.server.IInputInterface

@RunWith(AndroidJUnit4::class)
class CursorShortcutTest {
    @Test
    fun graveKeyTogglesCursorWhenProfileHasNoMouseAimRule() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = RecordingInput(context)
        val handler = KeyEventHandler(input)

        handler.handleEvent("EV_KEY KEY_GRAVE DOWN")
        handler.handleEvent("EV_KEY KEY_GRAVE DOWN")

        assertEquals(listOf("hide", "show"), input.cursorChanges)
    }

    private class RecordingInput(context: Context) : IInputInterface {
        override val keymapConfig = KeymapConfig(context).apply {
            keyGraveMouseAim = true
        }
        override val keymapProfile = KeymapProfile()
        override val callback: IRemoteServiceCallback
            get() = throw UnsupportedOperationException("Callback is not used by this test")
        override val keyEventHandler: KeyEventHandler
            get() = throw UnsupportedOperationException("Key event handler is supplied directly")
        override val mouseEventHandler = MouseEventHandler(this)
        override val isKeyboardBlocked = false

        val cursorChanges = mutableListOf<String>()

        override fun injectEvent(x: Float, y: Float, action: Int, pointerId: Int) = Unit
        override fun injectHoverEvent(x: Float, y: Float, pointerId: Int) = Unit
        override fun injectRightClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) = Unit
        override fun injectMiddleClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) = Unit
        override fun injectScroll(x: Float, y: Float, value: Float) = Unit
        override fun pauseResumeKeymap() = Unit
        override fun moveCursorX(x: Int) = Unit
        override fun moveCursorY(y: Int) = Unit
        override fun hideCursor() { cursorChanges.add("hide") }
        override fun showCursor() { cursorChanges.add("show") }
        override fun toggleKeyboardBlock() = Unit
    }
}
