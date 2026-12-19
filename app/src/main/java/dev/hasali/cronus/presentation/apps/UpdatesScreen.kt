package dev.hasali.cronus.presentation.apps

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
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
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppRelease
import dev.hasali.cronus.install.AppInstaller
import dev.hasali.cronus.install.AppUpdates
import dev.hasali.cronus.install.InstallState
import dev.hasali.cronus.install.UpdateNotifications
import dev.hasali.cronus.install.isActive
import dev.hasali.cronus.presentation.cronusApplication
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@Composable
fun UpdatesScreen(
    onAppClick: (packageName: String) -> Unit,
    viewModel: UpdatesViewModel = viewModel(factory = UpdatesViewModel.Factory),
) {
    val loadedUpdates by viewModel.updates.collectAsStateWithLifecycle()
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    ConfirmationPrompts(loadedUpdates.orEmpty())

    ScreenScaffold(scrollState = listState) { contentPadding ->
        val updates = loadedUpdates ?: return@ScreenScaffold
        if (updates.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.up_to_date), textAlign = TextAlign.Center)
            }
            return@ScreenScaffold
        }
        TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
            item {
                Button(
                    onClick = viewModel::updateAll,
                    modifier = Modifier.fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    enabled = updates.any { !it.state.isActive },
                    transformation = SurfaceTransformation(transformationSpec),
                    label = { Text(stringResource(R.string.update_all)) },
                )
            }
            items(updates, key = { it.release.app.packageName }) { update ->
                val app = update.release.app
                AppCard(
                    app,
                    onClick = { onAppClick(app.packageName) },
                    modifier = Modifier.fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    content = { UpdateStatus(update) },
                )
            }
        }
    }
}

/** Shows one prompt at a time, because more than one app can need confirmation. */
@Composable
private fun ConfirmationPrompts(updates: List<AppUpdate>) {
    val context = LocalContext.current
    val prompt = updates.firstNotNullOfOrNull { it.state as? InstallState.NeedsConfirmation }
    LaunchedEffect(prompt) {
        if (prompt != null) context.startActivity(prompt.intent)
    }
}

@Composable
private fun UpdateStatus(update: AppUpdate) {
    when (val state = update.state) {
        null -> Text(
            update.release.versionName,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        InstallState.Waiting -> Text(stringResource(R.string.waiting))

        InstallState.Deferred -> Text(stringResource(R.string.deferred))

        is InstallState.Downloading -> {
            val percent = stringResource(R.string.percent, state.percent)
            Text("${stringResource(R.string.downloading)} · $percent")
        }

        InstallState.Installing, is InstallState.NeedsConfirmation ->
            Text(stringResource(R.string.installing))

        is InstallState.Failed ->
            Text(stringResource(state.reason), color = MaterialTheme.colorScheme.error)
    }
}

data class AppUpdate(val release: AppRelease, val state: InstallState?)

class UpdatesViewModel(
    appUpdates: AppUpdates,
    private val appInstaller: AppInstaller,
    notifications: UpdateNotifications,
) : ViewModel() {
    init {
        notifications.cancelAvailable()
    }

    /** Null while loading. */
    val updates: StateFlow<List<AppUpdate>?> =
        combine(appUpdates.observe(), appInstaller.states) { releases, states ->
            releases.map { AppUpdate(it, states[it.app.packageName]) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun updateAll() {
        updates.value.orEmpty()
            .filter { !it.state.isActive }
            .forEach { appInstaller.start(it.release.app.packageName) }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val application = cronusApplication()
                UpdatesViewModel(
                    application.appUpdates,
                    application.appInstaller,
                    application.updateNotifications,
                )
            }
        }
    }
}
