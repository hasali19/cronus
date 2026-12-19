package dev.hasali.cronus.presentation.repos

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SplitSwitchButton
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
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
fun RepositoryListScreen(
    onRepositoryClick: (Long) -> Unit,
    onAddClick: () -> Unit,
    viewModel: RepositoryListViewModel = viewModel(factory = RepositoryListViewModel.Factory),
) {
    val repositories by viewModel.repositories.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val failures = updateState.failures.filter { failure ->
        repositories.any { it.id == failure.repositoryId }
    }
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(onClick = onAddClick) {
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
                    Text(stringResource(R.string.repositories))
                }
            }
            if (repositories.any { it.enabled }) {
                updateButton(
                    R.string.update_all,
                    updateState.progress,
                    onClick = viewModel::updateAll,
                    transformationSpec,
                )
            }
            items(failures) {
                UpdateFailureText("${it.repositoryName}: ${stringResource(it.reason)}")
            }
            items(repositories, key = { it.id }) { repository ->
                SplitSwitchButton(
                    checked = repository.enabled,
                    onCheckedChange = { viewModel.setEnabled(repository.id, it) },
                    toggleContentDescription = stringResource(R.string.enabled),
                    onContainerClick = { onRepositoryClick(repository.id) },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                    secondaryLabel = {
                        Text(
                            repository.displayAddress(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    label = {
                        Text(repository.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                )
            }
        }
    }
}

class RepositoryListViewModel(
    private val application: Application,
    private val store: RepositoryStore,
    indexUpdater: IndexUpdater,
) : ViewModel() {
    val repositories: StateFlow<List<Repository>> = store.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val updateState: StateFlow<IndexUpdateState> = indexUpdater.state

    fun updateAll() = IndexUpdateWorker.startAll(application)

    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            store.setEnabled(id, enabled)
            if (enabled) IndexUpdateWorker.start(application, id)
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val application = cronusApplication()
                RepositoryListViewModel(
                    application,
                    application.repositoryStore,
                    application.indexUpdater,
                )
            }
        }
    }
}

fun Repository.displayAddress(): String = address.substringAfter("://")
