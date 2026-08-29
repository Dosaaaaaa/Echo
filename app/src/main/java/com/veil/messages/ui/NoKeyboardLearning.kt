package com.veil.messages.ui

import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession

/**
 * Tells the keyboard not to learn from anything typed inside [content].
 *
 * Echo declares no `INTERNET` permission, so the app itself cannot leak a message. The
 * keyboard drawing on top of it is a different process with its own network access, and by
 * default it studies everything typed into every field — building a personal dictionary that
 * Gboard and SwiftKey both sync to an account. For an app whose entire premise is that
 * nothing leaves the phone, that is the one uncontrolled way out, and it is closed by a
 * single `EditorInfo` flag that Compose gives no direct way to set.
 *
 * `KeyboardOptions` only reaches `privateImeOptions`, which is a vendor-specific string and
 * not this flag. So the text-input session is intercepted instead and the flag is OR-ed into
 * the `EditorInfo` the IME is handed. Applying it once at the root — rather than field by
 * field — means a text field added later is covered without anyone having to remember.
 *
 * The flag is advisory: a keyboard is free to ignore it, and a deliberately malicious one
 * will. It is honoured by the major keyboards, which is the realistic threat here.
 * `IME_FLAG_NO_PERSONALIZED_LEARNING` is API 26, and minSdk is 26.
 *
 * The passcode keypad does not rely on this — it is drawn in-app and never starts an IME
 * session at all.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NoKeyboardLearning(content: @Composable () -> Unit) {
    val interceptor = remember {
        object : PlatformTextInputInterceptor {
            override suspend fun interceptStartInputMethod(
                request: PlatformTextInputMethodRequest,
                nextHandler: PlatformTextInputSession
            ): Nothing {
                val incognito = object : PlatformTextInputMethodRequest {
                    override fun createInputConnection(outAttributes: EditorInfo) =
                        // Let Compose fill the EditorInfo first, then add the flag — the
                        // framework passes the finished object to the IME afterwards.
                        request.createInputConnection(outAttributes).also {
                            outAttributes.imeOptions = outAttributes.imeOptions or
                                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        }
                }
                nextHandler.startInputMethod(incognito)
            }
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}
