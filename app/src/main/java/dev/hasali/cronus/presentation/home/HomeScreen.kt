package dev.hasali.cronus.presentation.home

import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.touchTargetAwareSize
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.install.AppUpdates
import dev.hasali.cronus.presentation.cronusApplication
import dev.hasali.cronus.presentation.rememberTextInput
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Composable
fun HomeScreen(
    onSearch: (String) -> Unit,
    onUpdatesClick: () -> Unit,
    onBrowseClick: () -> Unit,
    onRepositoriesClick: () -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val appCount by viewModel.appCount.collectAsStateWithLifecycle()
    val updateCount by viewModel.updateCount.collectAsStateWithLifecycle()
    val hasApps = (appCount ?: 0) > 0
    val openTextInput = rememberTextInput(EditorInfo.IME_ACTION_SEARCH) { _, text ->
        if (text.isNotEmpty()) onSearch(text)
    }
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
            item {
                val label = stringResource(R.string.search_apps)
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FilledIconButton(
                        onClick = { openTextInput("query", label) },
                        modifier = Modifier.touchTargetAwareSize(44.dp),
                        enabled = hasApps,
                    ) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = label)
                    }
                }
            }
            if (updateCount > 0) {
                item {
                    Button(
                        onClick = onUpdatesClick,
                        modifier = Modifier.fillMaxWidth()
                            .transformedHeight(this, transformationSpec),
                        transformation = SurfaceTransformation(transformationSpec),
                        secondaryLabel = {
                            Text(
                                pluralStringResource(R.plurals.app_count, updateCount, updateCount)
                            )
                        },
                        label = { Text(stringResource(R.string.updates)) },
                    )
                }
            }
            item {
                val count = appCount
                Button(
                    onClick = onBrowseClick,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformationSpec),
                    enabled = hasApps,
                    colors = ButtonDefaults.filledTonalButtonColors(),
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
                    label = { Text(stringResource(R.string.browse_all)) },
                )
            }
            item {
                Button(
                    onClick = onRepositoriesClick,
                    modifier = Modifier.fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    transformation = SurfaceTransformation(transformationSpec),
                    label = { Text(stringResource(R.string.repositories)) },
                )
            }
        }
    }
}

class HomeViewModel(appStore: AppStore, appUpdates: AppUpdates) : ViewModel() {
    val appCount: StateFlow<Long?> = appStore.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val updateCount: StateFlow<Int> = appUpdates.observe()
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val application = cronusApplication()
                HomeViewModel(application.appStore, application.appUpdates)
            }
        }
    }
}
