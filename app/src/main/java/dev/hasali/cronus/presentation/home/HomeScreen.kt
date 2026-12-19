package dev.hasali.cronus.presentation.home

import android.app.Application
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.index.IndexUpdateState
import dev.hasali.cronus.index.IndexUpdateWorker
import dev.hasali.cronus.index.IndexUpdater
import dev.hasali.cronus.presentation.cronusApplication
import dev.hasali.cronus.presentation.rememberTextInput
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@Composable
fun HomeScreen(
    onSearch: (String) -> Unit,
    onRepositoriesClick: () -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val appCount by viewModel.appCount.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val openTextInput = rememberTextInput(EditorInfo.IME_ACTION_SEARCH) { _, text ->
        if (text.isNotEmpty()) onSearch(text)
    }
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(stringResource(R.string.app_name))
                }
            }
            item {
                val label = stringResource(R.string.search_apps)
                val count = appCount
                Button(
                    onClick = { openTextInput("query", label) },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    enabled = count != null && count > 0,
                    transformation = SurfaceTransformation(transformationSpec),
                    secondaryLabel = {
                        when (count) {
                            null -> Unit
                            0L -> Text(stringResource(R.string.update_needed))
                            else -> Text(
                                pluralStringResource(R.plurals.app_count, count.toInt(), count)
                            )
                        }
                    },
                    label = { Text(label) },
                )
            }
            item {
                val progress = updateState.progress
                Button(
                    onClick = viewModel::update,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    enabled = progress == null,
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    transformation = SurfaceTransformation(transformationSpec),
                    secondaryLabel = progress?.let { { ProgressText(it) } },
                    label = {
                        Text(
                            stringResource(
                                if (progress == null) R.string.update_index else R.string.updating
                            )
                        )
                    },
                )
            }
            items(updateState.failures) { failure ->
                Text(
                    "${failure.repositoryName}: ${stringResource(failure.reason)}",
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .transformedHeight(this, transformationSpec),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                Button(
                    onClick = onRepositoriesClick,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    transformation = SurfaceTransformation(transformationSpec),
                    label = { Text(stringResource(R.string.repositories)) },
                )
            }
        }
    }
}

@Composable
private fun ProgressText(progress: IndexUpdateState.Progress) {
    val status = progress.percent?.let { stringResource(R.string.percent, it) }
        ?: stringResource(R.string.processing)
    Text("$status · ${progress.repositoryName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
}

class HomeViewModel(
    private val application: Application,
    appStore: AppStore,
    indexUpdater: IndexUpdater,
) : ViewModel() {
    val appCount: StateFlow<Long?> = appStore.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val updateState: StateFlow<IndexUpdateState> = indexUpdater.state

    fun update() = IndexUpdateWorker.start(application)

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val application = cronusApplication()
                HomeViewModel(application, application.appStore, application.indexUpdater)
            }
        }
    }
}
