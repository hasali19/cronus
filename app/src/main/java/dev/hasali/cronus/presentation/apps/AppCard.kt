package dev.hasali.cronus.presentation.apps

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import dev.hasali.cronus.data.AppListItem

@Composable
fun AppCard(
    app: AppListItem,
    onClick: () -> Unit,
    modifier: Modifier,
    transformation: SurfaceTransformation,
    content: (@Composable () -> Unit)? = app.summary?.let { summary ->
        { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    },
) {
    TitleCard(
        onClick = onClick,
        modifier = modifier,
        transformation = transformation,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.icon, app.name, size = 24.dp)
                Spacer(Modifier.width(8.dp))
                Text(app.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        content = content?.let { { it() } },
    )
}
