package dev.hasali.cronus.presentation.search

import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppSearchResult
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.presentation.cronusApplication
import dev.hasali.cronus.presentation.rememberTextInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

@Composable
fun SearchScreen(viewModel: SearchViewModel = viewModel(factory = SearchViewModel.Factory)) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val openTextInput = rememberTextInput(EditorInfo.IME_ACTION_SEARCH) { _, text ->
        if (text.isNotEmpty()) viewModel.search(text)
    }
    val searchLabel = stringResource(R.string.search_apps)
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(onClick = { openTextInput("query", searchLabel) }) {
                Text(stringResource(R.string.search))
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(query, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            val apps = results ?: return@TransformingLazyColumn
            if (apps.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_apps_found),
                        modifier = Modifier.fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .transformedHeight(this, transformationSpec),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(apps, key = { it.packageName }) { app ->
                AppCard(
                    app,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                )
            }
        }
    }
}

/** Shows the full summary and where the app comes from when tapped. */
@Composable
private fun AppCard(
    app: AppSearchResult,
    modifier: Modifier,
    transformation: SurfaceTransformation,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TitleCard(
        onClick = { expanded = !expanded },
        modifier = modifier,
        transformation = transformation,
        title = { Text(app.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        subtitle = if (expanded) {
            {
                Text(app.packageName, style = MaterialTheme.typography.bodyExtraSmall)
                Text(app.repositoryName, style = MaterialTheme.typography.bodyExtraSmall)
            }
        } else null,
        content = app.summary?.let { summary ->
            {
                Text(
                    summary,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

class SearchViewModel(
    private val savedStateHandle: SavedStateHandle,
    appStore: AppStore,
) : ViewModel() {
    val query: StateFlow<String> = savedStateHandle.getStateFlow(QUERY, "")

    /** Null while the first search is running. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<List<AppSearchResult>?> = query
        .flatMapLatest { appStore.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun search(query: String) {
        savedStateHandle[QUERY] = query
    }

    companion object {
        const val QUERY = "query"

        val Factory = viewModelFactory {
            initializer { SearchViewModel(createSavedStateHandle(), cronusApplication().appStore) }
        }
    }
}
