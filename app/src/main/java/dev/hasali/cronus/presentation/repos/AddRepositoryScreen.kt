package dev.hasali.cronus.presentation.repos

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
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
import dev.hasali.cronus.R
import dev.hasali.cronus.data.normalizeFingerprint
import dev.hasali.cronus.data.parseRepositoryAddress
import dev.hasali.cronus.index.IndexUpdater
import dev.hasali.cronus.install.AppUpdates
import dev.hasali.cronus.presentation.cronusApplication
import dev.hasali.cronus.presentation.rememberTextInput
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
    val openTextInput = rememberTextInput { key, text ->
        viewModel.setValue(RepositoryField.valueOf(key), text)
    }
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(
                onClick = { viewModel.submit(onAdded) },
                enabled = viewModel.address.isNotBlank() && !viewModel.isAdding,
            ) {
                val percent = viewModel.percent
                Text(
                    when {
                        !viewModel.isAdding -> stringResource(R.string.add)
                        percent != null -> stringResource(R.string.percent, percent)
                        else -> stringResource(R.string.processing)
                    }
                )
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            // The app would be frozen when the screen turns off
            modifier = if (viewModel.isAdding) Modifier.keepScreenOn() else Modifier,
            contentPadding = contentPadding,
            state = listState,
        ) {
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
                    enabled = !viewModel.isAdding,
                    onClick = { openTextInput(field.name, label) },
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
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    transformation: SurfaceTransformation,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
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

class AddRepositoryViewModel(
    private val indexUpdater: IndexUpdater,
    private val appUpdates: AppUpdates,
) : ViewModel() {
    var address by mutableStateOf("")
    var fingerprint by mutableStateOf("")
    var name by mutableStateOf("")

    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    var isAdding by mutableStateOf(false)
        private set

    /** Null while the index is being processed. */
    var percent by mutableStateOf<Int?>(null)
        private set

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
        if (isAdding) return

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

        error = null
        percent = 0
        isAdding = true
        viewModelScope.launch {
            error = indexUpdater.add(name.ifBlank { parsed.host }, parsed.url, fingerprint) {
                percent = it
            }
            if (error == null) appUpdates.notifyAvailable(repeat = true)
            isAdding = false
            if (error == null) onAdded()
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val application = cronusApplication()
                AddRepositoryViewModel(application.indexUpdater, application.appUpdates)
            }
        }
    }
}
