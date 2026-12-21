package net.kravos.adblock.ui.components

import android.view.KeyEvent as AKey
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp

/**
 * Text field that behaves on Android TV: D-pad focus only highlights it, the keyboard opens on OK/center,
 * and up/down/back leave the field instead of getting trapped in the on-screen keyboard.
 * On phones it is a plain OutlinedTextField.
 */
@Composable
fun KTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    if (!LocalTv.current) {
        OutlinedTextField(value, onValueChange, modifier, label = label, placeholder = placeholder, singleLine = singleLine,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions)
        return
    }
    var editing by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    val kb = LocalSoftwareKeyboardController.current
    if (!editing) {
        Panel(modifier, onClick = { editing = true }) {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (label != null) androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
                ) { androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.labelMedium) { label() } }
                if (value.isNotEmpty()) Text(value, maxLines = if (singleLine) 1 else 6)
                else if (placeholder != null) androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.outline,
                ) { placeholder() }
                else Text("OK za unos", color = MaterialTheme.colorScheme.outline)
            }
        }
    } else {
        val done = KeyboardActions(
            onDone = { keyboardActions.onDone?.invoke(this); editing = false },
            onSearch = { keyboardActions.onSearch?.invoke(this); editing = false; kb?.hide() },
            onGo = { keyboardActions.onGo?.invoke(this); editing = false },
            onSend = { keyboardActions.onSend?.invoke(this); editing = false },
            onNext = { editing = false; fm.moveFocus(FocusDirection.Down) },
        )
        OutlinedTextField(
            value, onValueChange,
            modifier
                .focusRequester(fr)
                .onFocusChanged { if (it.hasFocus) hadFocus = true else if (hadFocus && editing) { hadFocus = false; editing = false } }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.nativeKeyEvent.keyCode) {
                        AKey.KEYCODE_DPAD_DOWN -> { kb?.hide(); editing = false; fm.moveFocus(FocusDirection.Down); true }
                        AKey.KEYCODE_DPAD_UP -> { kb?.hide(); editing = false; fm.moveFocus(FocusDirection.Up); true }
                        AKey.KEYCODE_BACK, AKey.KEYCODE_ESCAPE -> { kb?.hide(); editing = false; true }
                        else -> false
                    }
                },
            label = label, placeholder = placeholder, singleLine = singleLine,
            keyboardOptions = if (keyboardOptions.imeAction == androidx.compose.ui.text.input.ImeAction.Default)
                keyboardOptions.copy(imeAction = androidx.compose.ui.text.input.ImeAction.Done) else keyboardOptions,
            keyboardActions = done,
        )
        LaunchedEffect(Unit) { fr.requestFocus(); kb?.show() }
    }
}
