package dev.hasali.cronus.presentation.repos

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import dev.hasali.cronus.index.IndexUpdateState

/** Shows the [progress] of any update, because only one can run at a time. */
fun TransformingLazyColumnScope.updateButton(
    @StringRes label: Int,
    progress: IndexUpdateState.Progress?,
    onClick: () -> Unit,
    spec: TransformationSpec,
) {
    item {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
            enabled = progress == null,
            colors = ButtonDefaults.filledTonalButtonColors(),
            transformation = SurfaceTransformation(spec),
            secondaryLabel = progress?.let { { ProgressText(it) } },
            label = { Text(stringResource(if (progress == null) label else R.string.updating)) },
        )
    }
}

@Composable
fun UpdateFailureText(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun ProgressText(progress: IndexUpdateState.Progress) {
    val status = progress.percent?.let { stringResource(R.string.percent, it) }
        ?: stringResource(R.string.processing)
    Text("$status · ${progress.repositoryName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
}
