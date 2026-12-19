package dev.hasali.cronus.presentation

import android.app.RemoteInput
import android.content.Intent
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender

/** Returns a function that opens the system text input for the given key and label. */
@Composable
fun rememberTextInput(
    imeAction: Int = EditorInfo.IME_ACTION_DONE,
    onResult: (key: String, text: String) -> Unit,
): (key: String, label: String) -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val results = result.data?.let { RemoteInput.getResultsFromIntent(it) }
            ?: return@rememberLauncherForActivityResult
        for (key in results.keySet()) {
            results.getCharSequence(key)?.let { onResult(key, it.toString().trim()) }
        }
    }
    return { key, label -> launcher.launch(remoteInputIntent(key, label, imeAction)) }
}

private fun remoteInputIntent(key: String, label: String, imeAction: Int): Intent {
    val remoteInput = RemoteInput.Builder(key)
        .setLabel(label)
        .wearableExtender {
            setEmojisAllowed(false)
            setInputActionType(imeAction)
        }
        .build()
    return RemoteInputIntentHelper.createActionRemoteInputIntent().also {
        RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(remoteInput))
    }
}
