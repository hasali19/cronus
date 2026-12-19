package dev.hasali.cronus.presentation.repos

import android.app.Application
import android.text.format.DateUtils
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextDefaults
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import dev.hasali.cronus.R
import dev.hasali.cronus.data.Repository
import dev.hasali.cronus.data.RepositoryStore
import dev.hasali.cronus.index.IndexUpdateState
import dev.hasali.cronus.index.IndexUpdateWorker
import dev.hasali.cronus.index.IndexUpdater
import dev.hasali.cronus.presentation.cronusApplication
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Composable
fun RepositoryDetailScreen(
    onRemoved: () -> Unit,
    viewModel: RepositoryDetailViewModel = viewModel(factory = RepositoryDetailViewModel.Factory),
) {
    val repository by viewModel.repository.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val listState = rememberTransformingLazyColumnState()
    var confirmRemove by rememberSaveable { mutableStateOf(false) }

    val repo = repository
    if (repo != null && !repo.official) {
        ScreenScaffold(
            scrollState = listState,
            edgeButton = {
                EdgeButton(
                    onClick = { confirmRemove = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(stringResource(R.string.remove))
                }
            },
        ) { contentPadding ->
            RepositoryDetails(repo, updateState, listState, contentPadding, viewModel)
        }
    } else {
        ScreenScaffold(scrollState = listState) { contentPadding ->
            if (repo != null) {
                RepositoryDetails(repo, updateState, listState, contentPadding, viewModel)
            }
        }
    }

    AlertDialog(
        visible = confirmRemove,
        onDismissRequest = { confirmRemove = false },
        title = { Text(stringResource(R.string.remove_repository_title)) },
        text = { repository?.let { Text(it.name, textAlign = TextAlign.Center) } },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    confirmRemove = false
                    viewModel.remove(onRemoved)
                },
            )
        },
    )
}

@Composable
private fun RepositoryDetails(
    repo: Repository,
    updateState: IndexUpdateState,
    listState: TransformingLazyColumnState,
    contentPadding: PaddingValues,
    viewModel: RepositoryDetailViewModel,
) {
    val transformationSpec = rememberTransformationSpec()
    TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
        item {
            ListHeader(
                modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                transformation = SurfaceTransformation(transformationSpec),
            ) {
                Text(repo.name, textAlign = TextAlign.Center)
            }
        }
        item {
            Text(
                repo.address,
                modifier = Modifier.fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .transformedHeight(this, transformationSpec),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        item {
            SwitchButton(
                checked = repo.enabled,
                onCheckedChange = viewModel::setEnabled,
                modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                transformation = SurfaceTransformation(transformationSpec),
                label = { Text(stringResource(R.string.enabled)) },
            )
        }
        if (repo.enabled) {
            updateButton(
                R.string.update,
                updateState.progress,
                onClick = viewModel::update,
                transformationSpec,
            )
            items(updateState.failures.filter { it.repositoryId == repo.id }) {
                UpdateFailureText(stringResource(it.reason))
            }
        }
        item {
            LastUpdatedText(
                repo.last_updated,
                modifier = Modifier.fillMaxWidth()
                    .padding(top = 8.dp)
                    .transformedHeight(this, transformationSpec),
            )
        }
        item {
            FingerprintText(
                repo.fingerprint,
                modifier = Modifier.fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .transformedHeight(this, transformationSpec)
                    .minimumVerticalContentPadding(
                        top = TextDefaults.minimumTopListContentPadding,
                        bottom = TextDefaults.minimumBottomListContentPadding,
                    ),
            )
        }
    }
}

@Composable
private fun LastUpdatedText(timestamp: Long?, modifier: Modifier = Modifier) {
    val text = if (timestamp == null) {
        stringResource(R.string.never_updated)
    } else {
        val time = DateUtils.formatDateTime(
            LocalContext.current,
            timestamp,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
        )
        stringResource(R.string.last_updated, time)
    }
    Text(
        text,
        modifier = modifier,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun FingerprintText(fingerprint: String?, modifier: Modifier = Modifier) {
    val text = if (fingerprint == null) {
        stringResource(R.string.no_fingerprint)
    } else {
        stringResource(R.string.fingerprint_value, fingerprint.chunked(4).joinToString(" "))
    }
    Text(
        text,
        modifier = modifier,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyExtraSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

class RepositoryDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val application: Application,
    private val store: RepositoryStore,
    indexUpdater: IndexUpdater,
) : ViewModel() {
    private val id: Long = checkNotNull(savedStateHandle["id"])

    val repository: StateFlow<Repository?> = store.observe(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val updateState: StateFlow<IndexUpdateState> = indexUpdater.state

    fun update() = IndexUpdateWorker.start(application, id)

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            store.setEnabled(id, enabled)
            if (enabled) update()
        }
    }

    fun remove(onRemoved: () -> Unit) {
        val repo = repository.value ?: return
        if (repo.official) return
        viewModelScope.launch {
            store.delete(repo)
            onRemoved()
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val application = cronusApplication()
                RepositoryDetailViewModel(
                    createSavedStateHandle(),
                    application,
                    application.repositoryStore,
                    application.indexUpdater,
                )
            }
        }
    }
}
