package dev.hasali.cronus.presentation.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import coil3.compose.AsyncImage
import org.fdroid.download.DownloadRequest

/** Shows the first letter of the [name] if there is no icon or it can't be loaded. */
@Composable
fun AppIcon(icon: DownloadRequest?, name: String, size: Dp, modifier: Modifier = Modifier) {
    var showLetter by remember(icon) { mutableStateOf(icon == null) }
    Box(
        modifier.size(size).clip(RoundedCornerShape(percent = 25)),
        contentAlignment = Alignment.Center,
    ) {
        if (showLetter) {
            Letter(name, size)
        } else {
            AsyncImage(
                model = icon,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                onError = { showLetter = true },
            )
        }
    }
}

@Composable
private fun Letter(name: String, size: Dp) {
    Box(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.firstOrNull { it.isLetterOrDigit() }?.uppercase().orEmpty(),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontSize = with(LocalDensity.current) { (size * 0.55f).toSp() },
        )
    }
}
