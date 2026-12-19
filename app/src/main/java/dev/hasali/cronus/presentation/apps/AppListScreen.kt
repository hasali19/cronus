package dev.hasali.cronus.presentation.apps

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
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
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppListItem
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.presentation.cronusApplication
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@Composable
fun AppListScreen(
    onAppClick: (packageName: String) -> Unit,
    viewModel: AppListViewModel = viewModel(factory = AppListViewModel.Factory),
) {
    val loadedApps by viewModel.apps.collectAsStateWithLifecycle()
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
            val apps = loadedApps ?: return@TransformingLazyColumn
            if (apps.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_apps_found),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(apps, key = { it.packageName }) { app ->
                AppCard(
                    app,
                    onClick = { onAppClick(app.packageName) },
                    modifier = Modifier.fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                )
            }
        }
    }
}

class AppListViewModel(appStore: AppStore) : ViewModel() {
    /** Null while loading. */
    val apps: StateFlow<List<AppListItem>?> = appStore.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    companion object {
        val Factory = viewModelFactory {
            initializer { AppListViewModel(cronusApplication().appStore) }
        }
    }
}
