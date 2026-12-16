package io.github.rozeraf.n3tweaks

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Busy(pad: PaddingValues) = Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
    CircularProgressIndicator()
}

@Composable
fun Failed(pad: PaddingValues, out: Sh.Out) = Page(pad) {
    item {
        BigCard(
            "Не удалось прочитать данные",
            "Проверь, что Shizuku работает, и нажми «Обновить» вверху.\n${out.text.trim().take(200)}".trim(),
        )
    }
}

fun toastFailed(ctx: Context, what: String, out: Sh.Out) =
    Toast.makeText(ctx, "$what: не получилось. ${out.text.trim().take(100)}".trim(), Toast.LENGTH_LONG).show()

@Composable
fun Page(pad: PaddingValues, content: LazyListScope.() -> Unit) = LazyColumn(
    contentPadding = PaddingValues(
        start = 16.dp, end = 16.dp,
        top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 16.dp,
    ),
    content = content,
)

/** A card whose rows are created only when they scroll into view. */
fun <T> LazyListScope.rows(list: List<T>, row: @Composable (T) -> Unit) = itemsIndexed(list) { i, it ->
    val top = if (i == 0) 12.dp else 0.dp
    val last = i == list.lastIndex
    val bottom = if (last) 12.dp else 0.dp
    Surface(
        Modifier.padding(bottom = if (last) 8.dp else 0.dp),
        RoundedCornerShape(top, top, bottom, bottom),
        MaterialTheme.colorScheme.surfaceContainer,
    ) { row(it) }
}

fun LazyListScope.header(text: String, note: String? = null) = item {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.padding(bottom = 8.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    content = content,
)

@Composable
fun BigCard(title: String, text: String, share: Float? = null) = Card(
    Modifier.padding(bottom = 8.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (share != null) LinearProgressIndicator({ share }, Modifier.fillMaxWidth())
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Row(
    title: String,
    note: String?,
    value: String? = null,
    icon: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) = ListItem(
    modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    leadingContent = icon?.let { { AppIcon(it) } },
    headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    supportingContent = note?.let { { Text(it) } },
    trailingContent = trailing ?: value?.let { { Text(it, style = MaterialTheme.typography.titleMedium) } },
)

@Composable
fun SwitchRow(title: String, note: String?, on: Boolean, enabled: Boolean, icon: String? = null, onChange: (Boolean) -> Unit) =
    Row(title, note, icon = icon, trailing = { Switch(on, onChange, enabled = enabled) })

@Composable
private fun AppIcon(pkg: String) {
    val pm = LocalContext.current.packageManager
    val image by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.size(40.dp)) { image?.let { Image(it, null, Modifier.fillMaxSize()) } }
}
