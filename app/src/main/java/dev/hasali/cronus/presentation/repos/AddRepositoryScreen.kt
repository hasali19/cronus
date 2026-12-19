package dev.hasali.cronus.presentation.repos

import android.app.RemoteInput
import android.content.Intent
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender
import dev.hasali.cronus.R
import dev.hasali.cronus.data.RepositoryStore
import dev.hasali.cronus.data.normalizeFingerprint
import dev.hasali.cronus.data.parseRepositoryAddress
import dev.hasali.cronus.presentation.cronusApplication
import kotlinx.coroutines.launch

enum class RepositoryField(@get:StringRes val label: Int, @get:StringRes val placeholder: Int) {
    Address(R.string.address, R.string.required),
    Fingerprint(R.string.fingerprint, R.string.optional),
    Name(R.string.name, R.string.optional),
}

@Composable
fun AddRepositoryScreen(
    onAdded: () -> Unit,
    viewModel: AddRepositoryViewModel = viewModel(factory = AddRepositoryViewModel.Factory),
) {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val results = result.data?.let { RemoteInput.getResultsFromIntent(it) }
            ?: return@rememberLauncherForActivityResult
        for (field in RepositoryField.entries) {
            results.getCharSequence(field.name)?.let { viewModel.setValue(field, it.toString().trim()) }
        }
    }
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(
                onClick = { viewModel.submit(onAdded) },
                enabled = viewModel.address.isNotBlank(),
            ) {
                Text(stringResource(R.string.add))
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(stringResource(R.string.add_repository))
                }
            }
            items(RepositoryField.entries) { field ->
                val label = stringResource(field.label)
                FieldButton(
                    label = label,
                    value = viewModel.valueOf(field),
                    placeholder = field.placeholder,
                    onClick = { launcher.launch(remoteInputIntent(field.name, label)) },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                )
            }
            viewModel.error?.let { error ->
                item {
                    Text(
                        stringResource(error),
                        modifier = Modifier.fillMaxWidth()
                            .padding(top = 8.dp)
                            .transformedHeight(this, transformationSpec),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun FieldButton(
    label: String,
    value: String,
    @StringRes placeholder: Int,
    onClick: () -> Unit,
    modifier: Modifier,
    transformation: SurfaceTransformation,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        transformation = transformation,
        colors = ButtonDefaults.filledTonalButtonColors(),
        secondaryLabel = {
            Text(
                value.ifEmpty { stringResource(placeholder) },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        label = { Text(label) },
    )
}

private fun remoteInputIntent(key: String, label: String): Intent {
    val remoteInput = RemoteInput.Builder(key)
        .setLabel(label)
        .wearableExtender {
            setEmojisAllowed(false)
            setInputActionType(EditorInfo.IME_ACTION_DONE)
        }
        .build()
    return RemoteInputIntentHelper.createActionRemoteInputIntent().also {
        RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(remoteInput))
    }
}

class AddRepositoryViewModel(private val store: RepositoryStore) : ViewModel() {
    var address by mutableStateOf("")
    var fingerprint by mutableStateOf("")
    var name by mutableStateOf("")

    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    private var submitting = false

    fun valueOf(field: RepositoryField): String = when (field) {
        RepositoryField.Address -> address
        RepositoryField.Fingerprint -> fingerprint
        RepositoryField.Name -> name
    }

    fun setValue(field: RepositoryField, value: String) {
        when (field) {
            RepositoryField.Address -> address = value
            RepositoryField.Fingerprint -> fingerprint = value
            RepositoryField.Name -> name = value
        }
        error = null
    }

    fun submit(onAdded: () -> Unit) {
        if (submitting) return

        val parsed = parseRepositoryAddress(address)
        if (parsed == null) {
            error = R.string.error_invalid_address
            return
        }

        val fingerprint = if (fingerprint.isBlank()) {
            parsed.fingerprint
        } else {
            normalizeFingerprint(fingerprint) ?: run {
                error = R.string.error_invalid_fingerprint
                return
            }
        }

        submitting = true
        viewModelScope.launch {
            val result = store.add(name.ifBlank { parsed.host }, parsed.url, fingerprint)
            submitting = false
            when (result) {
                is RepositoryStore.AddResult.Added -> onAdded()
                RepositoryStore.AddResult.AlreadyExists -> error = R.string.error_already_exists
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { AddRepositoryViewModel(cronusApplication().repositoryStore) }
        }
    }
}
