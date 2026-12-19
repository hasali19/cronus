package dev.hasali.cronus.presentation.apps

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextDefaults
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import coil3.compose.AsyncImage
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppDetails
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.install.AppInstaller
import dev.hasali.cronus.install.InstallState
import dev.hasali.cronus.install.InstalledApp
import dev.hasali.cronus.install.InstalledApps
import dev.hasali.cronus.presentation.cronusApplication
import java.util.Date
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.fdroid.download.DownloadRequest

@Composable
fun AppDetailScreen(
    viewModel: AppDetailViewModel = viewModel(factory = AppDetailViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val app = state?.app
    val whatsNew = remember(app) { app?.version?.whatsNew.toParagraphs() }
    val description = remember(app) { app?.description.toParagraphs() }
    var openScreenshot by rememberSaveable { mutableIntStateOf(0) }
    var showScreenshot by rememberSaveable { mutableStateOf(false) }
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    var showDescription by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
            if (app != null) {
                summary(app, transformationSpec)
                installButtons(
                    app,
                    state?.installed,
                    state?.installState,
                    onInstall = viewModel::install,
                    onUninstall = viewModel::uninstall,
                    transformationSpec,
                )
                screenshots(
                    app.screenshots,
                    onClick = {
                        openScreenshot = it
                        showScreenshot = true
                    },
                )
                facts(app)
                antiFeatures(app.version.antiFeatures, transformationSpec)
                textPreview(
                    R.string.whats_new,
                    whatsNew,
                    onClick = { showWhatsNew = true },
                    transformationSpec,
                )
                textPreview(
                    R.string.description,
                    description,
                    onClick = { showDescription = true },
                    transformationSpec,
                )
            } else if (state != null) {
                item {
                    Text(
                        stringResource(R.string.app_unavailable),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    Dialog(visible = showScreenshot, onDismissRequest = { showScreenshot = false }) {
        AsyncImage(
            model = app?.screenshots?.getOrNull(openScreenshot),
            contentDescription = stringResource(R.string.screenshot, openScreenshot + 1),
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        )
    }

    TextDialog(R.string.whats_new, whatsNew, showWhatsNew, onDismiss = { showWhatsNew = false })
    TextDialog(
        R.string.description,
        description,
        showDescription,
        onDismiss = { showDescription = false },
    )
}

@Composable
private fun TextDialog(
    title: Int,
    paragraphs: List<String>,
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    Dialog(visible = visible, onDismissRequest = onDismiss) {
        val listState = rememberTransformingLazyColumnState()
        val transformationSpec = rememberTransformationSpec()
        ScreenScaffold(scrollState = listState) { contentPadding ->
            TransformingLazyColumn(contentPadding = contentPadding, state = listState) {
                sectionHeader(title, transformationSpec)
                items(paragraphs) { paragraph ->
                    Text(
                        paragraph,
                        modifier = sectionItem(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun TransformingLazyColumnScope.summary(app: AppDetails, spec: TransformationSpec) {
    item {
        Box(
            Modifier.fillMaxWidth()
                .minimumVerticalContentPadding(IconButtonDefaults.minimumVerticalListContentPadding),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(app.icon, app.name, size = 48.dp)
        }
    }
    item {
        ListHeader(
            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
            transformation = SurfaceTransformation(spec),
        ) {
            Text(app.name, textAlign = TextAlign.Center)
        }
    }
    if (app.summary != null) {
        item {
            Text(
                app.summary,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun TransformingLazyColumnScope.screenshots(
    screenshots: List<DownloadRequest>,
    onClick: (index: Int) -> Unit,
) {
    if (screenshots.isEmpty()) return
    item {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).height(SCREENSHOT_HEIGHT),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(screenshots) { index, screenshot ->
                AsyncImage(
                    model = screenshot,
                    contentDescription = stringResource(R.string.screenshot, index + 1),
                    // The width is unknown until the image is loaded
                    modifier = Modifier.fillMaxHeight()
                        .widthIn(min = SCREENSHOT_HEIGHT / 2)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { onClick(index) },
                )
            }
        }
    }
}

private fun TransformingLazyColumnScope.facts(app: AppDetails) {
    item { Fact(R.string.version, app.version.name) }
    if (app.version.size != null) {
        item {
            val size = Formatter.formatShortFileSize(LocalContext.current, app.version.size)
            Fact(R.string.size, size)
        }
    }
    item {
        val date = DateFormat.getMediumDateFormat(LocalContext.current)
            .format(Date(app.version.added))
        Fact(R.string.released, date)
    }
    if (app.author != null) {
        item { Fact(R.string.author, app.author) }
    }
    if (app.license != null) {
        item { Fact(R.string.license, app.license) }
    }
    item { Fact(R.string.repository, app.repositoryName) }
    item { Fact(R.string.package_name, app.packageName) }
}

private fun TransformingLazyColumnScope.antiFeatures(
    antiFeatures: List<AppDetails.AntiFeature>,
    spec: TransformationSpec,
) {
    if (antiFeatures.isEmpty()) return
    sectionHeader(R.string.anti_features, spec)
    items(antiFeatures) { antiFeature ->
        Column(sectionItem()) {
            Text(
                antiFeature.id,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelMedium,
            )
            if (antiFeature.reason != null) {
                Text(antiFeature.reason, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun TransformingLazyColumnScope.textPreview(
    title: Int,
    paragraphs: List<String>,
    onClick: () -> Unit,
    spec: TransformationSpec,
) {
    if (paragraphs.isEmpty()) return
    sectionHeader(title, spec)
    item {
        var isTruncated by remember { mutableStateOf(false) }
        Text(
            paragraphs.joinToString("\n"),
            modifier = Modifier.clickable(enabled = isTruncated, onClick = onClick)
                .then(sectionItem()),
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { isTruncated = it.hasVisualOverflow },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun TransformingLazyColumnScope.sectionHeader(title: Int, spec: TransformationSpec) {
    item {
        ListSubHeader(
            modifier = Modifier.fillMaxWidth()
                .transformedHeight(this, spec)
                .minimumVerticalContentPadding(
                    top = ListHeaderDefaults.minimumTopListContentPadding,
                    bottom = ListHeaderDefaults.minimumBottomListContentPadding,
                ),
            transformation = SurfaceTransformation(spec),
        ) {
            Text(stringResource(title))
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.Fact(label: Int, value: String) {
    Column(sectionItem()) {
        Text(
            stringResource(label),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private val SCREENSHOT_HEIGHT = 140.dp

/** Keeps text clear of the curved screen edge if it's the first or last item. */
@Composable
private fun TransformingLazyColumnItemScope.sectionItem(): Modifier =
    Modifier.fillMaxWidth()
        .minimumVerticalContentPadding(
            top = TextDefaults.minimumTopListContentPadding,
            bottom = TextDefaults.minimumBottomListContentPadding,
        )
        .padding(horizontal = 12.dp, vertical = 2.dp)

/** Index texts mix HTML with plain line breaks. */
private fun String?.toParagraphs(): List<String> {
    val html = orEmpty().replace("\n", "<br>")
    return HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT)
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}

/** [app] is null if it's no longer in any enabled repository. */
data class AppDetailState(
    val app: AppDetails?,
    val installed: InstalledApp?,
    val installState: InstallState?,
)

class AppDetailViewModel(
    savedStateHandle: SavedStateHandle,
    appStore: AppStore,
    installedApps: InstalledApps,
    private val appInstaller: AppInstaller,
) : ViewModel() {
    private val packageName: String = checkNotNull(savedStateHandle[PACKAGE_NAME])

    /** Null while loading. */
    val state: StateFlow<AppDetailState?> =
        combine(
            appStore.observeDetails(packageName),
            installedApps.observe(packageName),
            appInstaller.observe(packageName),
            ::AppDetailState,
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun install() = appInstaller.start(packageName)

    fun uninstall() = appInstaller.uninstall(packageName)

    companion object {
        const val PACKAGE_NAME = "packageName"

        val Factory = viewModelFactory {
            initializer {
                val application = cronusApplication()
                AppDetailViewModel(
                    createSavedStateHandle(),
                    application.appStore,
                    application.installedApps,
                    application.appInstaller,
                )
            }
        }
    }
}
