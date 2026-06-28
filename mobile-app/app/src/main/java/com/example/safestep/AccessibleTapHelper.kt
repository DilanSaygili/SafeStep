package com.example.safestep

import android.os.Handler
import android.widget.Button
import android.widget.TextView

object AccessibleTapHelper {

    private const val BUTTON_DOUBLE_TAP_WINDOW_MS = 350L
    private const val SINGLE_TAP_SPEECH_DELAY_MS = BUTTON_DOUBLE_TAP_WINDOW_MS + 80L

    fun setupReadableText(
        view: TextView,
        textProvider: () -> String,
        shouldUseTalkBackCompatibleMode: () -> Boolean,
        speak: (String) -> Unit
    ) {
        view.isClickable = true
        view.isFocusable = true
        view.contentDescription = textProvider()
        view.setOnClickListener {
            if (!shouldUseTalkBackCompatibleMode()) speak(textProvider())
        }
    }

    fun setupSpeakAndDoButton(
        button: Button,
        hintProvider: () -> String,
        handler: Handler,
        shouldUseTalkBackCompatibleMode: () -> Boolean,
        speak: (String) -> Unit,
        onAction: () -> Unit
    ) {
        var lastTap = 0L
        var pendingSingleTapSpeech: Runnable? = null
        button.contentDescription = hintProvider()
        button.setOnClickListener {
            if (shouldUseTalkBackCompatibleMode()) {
                onAction()
                return@setOnClickListener
            }

            val now = System.currentTimeMillis()
            if (lastTap != 0L && now - lastTap <= BUTTON_DOUBLE_TAP_WINDOW_MS) {
                pendingSingleTapSpeech?.let { handler.removeCallbacks(it) }
                pendingSingleTapSpeech = null
                lastTap = 0L
                onAction()
            } else {
                pendingSingleTapSpeech?.let { handler.removeCallbacks(it) }
                lastTap = now
                val tapTime = now
                val singleTapSpeech = Runnable {
                    if (lastTap == tapTime) {
                        lastTap = 0L
                        speak(hintProvider())
                    }
                }
                pendingSingleTapSpeech = singleTapSpeech
                handler.postDelayed(singleTapSpeech, SINGLE_TAP_SPEECH_DELAY_MS)
            }
        }
    }
}
