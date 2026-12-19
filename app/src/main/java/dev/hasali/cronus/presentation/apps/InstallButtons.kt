package dev.hasali.cronus.presentation.apps

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppDetails
import dev.hasali.cronus.install.InstallState
import dev.hasali.cronus.install.InstalledApp

fun TransformingLazyColumnScope.installButtons(
    app: AppDetails,
    installed: InstalledApp?,
    state: InstallState?,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
    spec: TransformationSpec,
) {
    val isInstalling = state != null && state !is InstallState.Failed
    if (isInstalling || installed == null || installed.versionCode < app.version.code) {
        installButton(isUpdate = installed != null, state, onInstall, spec)
    }
    if (installed != null && !isInstalling) {
        openButton(installed.launchIntent, spec)
        if (!installed.isSystemApp) uninstallButton(onUninstall, spec)
    }
}

private fun TransformingLazyColumnScope.installButton(
    isUpdate: Boolean,
    state: InstallState?,
    onInstall: () -> Unit,
    spec: TransformationSpec,
) {
    item {
        val context = LocalContext.current
        val label = when (state) {
            is InstallState.Downloading -> R.string.downloading
            InstallState.Installing, is InstallState.NeedsConfirmation -> R.string.installing
            is InstallState.Failed, null -> if (isUpdate) R.string.update else R.string.install
        }
        Button(
            onClick = {
                // The prompt is shown automatically, this is only needed if it was left unanswered
                if (state is InstallState.NeedsConfirmation) {
                    context.startActivity(state.intent)
                } else {
                    onInstall()
                }
            },
            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
            enabled = state !is InstallState.Downloading && state !is InstallState.Installing,
            transformation = SurfaceTransformation(spec),
            secondaryLabel = (state as? InstallState.Downloading)?.let {
                { Text(stringResource(R.string.percent, it.percent)) }
            },
            label = { Text(stringResource(label)) },
        )
        LaunchedEffect(state) {
            if (state is InstallState.NeedsConfirmation) context.startActivity(state.intent)
        }
    }
    if (state is InstallState.Failed) {
        item {
            Text(
                stringResource(state.reason),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun TransformingLazyColumnScope.openButton(
    launchIntent: Intent?,
    spec: TransformationSpec,
) {
    item {
        val context = LocalContext.current
        Button(
            onClick = { launchIntent?.let(context::startActivity) },
            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
            enabled = launchIntent != null,
            colors = ButtonDefaults.filledTonalButtonColors(),
            transformation = SurfaceTransformation(spec),
            label = {
                Text(
                    stringResource(if (launchIntent != null) R.string.open else R.string.installed)
                )
            },
        )
    }
}

private fun TransformingLazyColumnScope.uninstallButton(
    onUninstall: () -> Unit,
    spec: TransformationSpec,
) {
    item {
        Button(
            onClick = onUninstall,
            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
            colors = ButtonDefaults.filledTonalButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
            transformation = SurfaceTransformation(spec),
            label = { Text(stringResource(R.string.uninstall)) },
        )
    }
}
