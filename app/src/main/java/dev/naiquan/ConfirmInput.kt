package dev.naiquan

import android.view.KeyEvent as AndroidKey
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.input.indirect.IndirectPointerEvent
import androidx.compose.ui.input.indirect.IndirectPointerInputModifierNode
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import dev.naiquan.NativeTap.Source

/** Clickable processes confirm keys and indirect touches outside pointerInput.
 * Observe their preview phases without consuming or invoking the action. */
internal data class ConfirmInput(val deck: KeyDeck, val cap: KeyDeck.Key) :
    ModifierNodeElement<ConfirmInput.Node>() {
    override fun create() = Node(this)
    override fun update(node: Node) {
        node.input.cap.tap.cancel()
        node.input = this
    }

    class Node(var input: ConfirmInput) : Modifier.Node(), KeyInputModifierNode,
        IndirectPointerInputModifierNode, FocusEventModifierNode {
        override fun onPreKeyEvent(event: KeyEvent): Boolean {
            val e = event.nativeKeyEvent
            when (e.keyCode) {
                AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER,
                AndroidKey.KEYCODE_NUMPAD_ENTER, AndroidKey.KEYCODE_SPACE -> Unit
                else -> return false
            }
            val id = (e.deviceId.toLong() shl 32) or e.keyCode.toLong()
            if (e.isCanceled) input.cap.tap.cancel(Source.CONFIRM)
            else if (e.action == AndroidKey.ACTION_DOWN && e.repeatCount == 0)
                input.deck.nativeDown(input.cap, id, Source.CONFIRM)
            else if (e.action == AndroidKey.ACTION_UP)
                input.deck.nativeUp(input.cap, id, Source.CONFIRM)
            return false
        }

        override fun onKeyEvent(event: KeyEvent) = false

        override fun onIndirectPointerEvent(event: IndirectPointerEvent, pass: PointerEventPass) {
            if (pass != PointerEventPass.Initial) return
            for (c in event.changes) {
                if (c.pressed && !c.previousPressed) input.deck.nativeDown(input.cap, c.id.value, Source.INDIRECT)
                if (!c.pressed && c.previousPressed) input.deck.nativeUp(input.cap, c.id.value, Source.INDIRECT)
            }
        }

        override fun onCancelIndirectPointerInput() = input.cap.tap.cancel(Source.INDIRECT)

        override fun onFocusEvent(focusState: FocusState) {
            if (focusState.hasFocus) return
            input.cap.tap.cancel(Source.CONFIRM)
            onCancelIndirectPointerInput()
        }

        override fun onDetach() = input.cap.tap.cancel()
    }
}
