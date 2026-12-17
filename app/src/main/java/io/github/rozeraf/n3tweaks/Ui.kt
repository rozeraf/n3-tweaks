package io.github.rozeraf.n3tweaks

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val RADIUS = 24.dp

@Composable
fun Busy(pad: PaddingValues) = Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
    CircularProgressIndicator()
}

@Composable
fun Failed(pad: PaddingValues, out: Sh.Out) = Page(pad) {
    item {
        Notice(
            stringResource(R.string.read_failed),
            "${stringResource(R.string.read_failed_text)}\n${out.text.trim().take(200)}".trim(),
            error = true,
        )
    }
}

fun toast(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()

fun toastFailed(ctx: Context, what: String, out: Sh.Out) =
    toast(ctx, ctx.getString(R.string.action_failed, what, out.text.trim().take(100)).trim())

/** A question to ask before [action]. */
class Ask(val title: String, val text: String, @StringRes val button: Int, val action: () -> Unit)

@Composable
fun AskDialog(ask: Ask, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(ask.title) },
    text = { Text(ask.text) },
    confirmButton = { TextButton(onClick = { onClose(); ask.action() }) { Text(stringResource(ask.button)) } },
    dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
)

@Composable
fun Page(pad: PaddingValues, loading: Boolean = false, content: LazyListScope.() -> Unit) = Box {
    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 16.dp,
        ),
        content = content,
    )
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = pad.calculateTopPadding()))
}

/** A card whose rows are created only when they scroll into view. */
fun <T> LazyListScope.rows(list: List<T>, row: @Composable (T) -> Unit) = itemsIndexed(list) { i, it ->
    val top = if (i == 0) RADIUS else 0.dp
    val last = i == list.lastIndex
    val bottom = if (last) RADIUS else 0.dp
    Surface(
        Modifier.padding(bottom = if (last) 8.dp else 0.dp),
        RoundedCornerShape(top, top, bottom, bottom),
        MaterialTheme.colorScheme.surfaceContainer,
    ) { row(it) }
}

fun LazyListScope.header(text: String, note: String? = null) = item {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.fillMaxWidth().padding(bottom = 8.dp),
    RoundedCornerShape(RADIUS),
    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    content = content,
)

@Composable
fun Notice(title: String, text: String, error: Boolean = false) = Card(
    Modifier.fillMaxWidth().padding(bottom = 8.dp),
    RoundedCornerShape(RADIUS),
    CardDefaults.cardColors(
        containerColor = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
    ),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The main number of a screen. */
@Composable
fun Hero(label: String, value: String, share: Float, text: String) = Group {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // only the digits: the dot font's percent sign reads as "96"
            val digits = value.takeWhile { it.isDigit() || it in ".," }
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontFamily = DotFont)) { append(digits) }
                    withStyle(MaterialTheme.typography.headlineMedium.toSpanStyle()) { append(" " + value.removePrefix(digits).trim()) }
                },
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        DotBar(share)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DotBar(share: Float) {
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        Modifier.fillMaxWidth().height(6.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(share.coerceIn(0f, 1f), 0f..1f) },
    ) {
        val r = size.height / 2
        val count = (size.width / 10.dp.toPx()).toInt()
        val pitch = (size.width - 2 * r) / (count - 1)
        // something used is never shown as nothing
        val lit = (count * share).roundToInt().coerceIn(if (share > 0) 1 else 0, count)
        repeat(count) { drawCircle(if (it < lit) on else off, r, Offset(r + it * pitch, r)) }
    }
}

@Composable
fun Row(
    title: String,
    note: String?,
    value: String? = null,
    icon: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) = LayoutRow(
    (if (onClick != null) modifier.clickable(onClick = onClick) else modifier)
        .fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    if (icon != null) AppIcon(icon)
    Column(Modifier.weight(1f)) {
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (value != null) Text(value, style = MaterialTheme.typography.titleMedium)
    trailing?.invoke()
    if (onClick != null) {
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SwitchRow(title: String, note: String?, on: Boolean, enabled: Boolean, icon: String? = null, onChange: (Boolean) -> Unit) = Row(
    title, note,
    icon = icon,
    modifier = Modifier.toggleable(on, enabled, Role.Switch, onChange),
    trailing = {
        // the default disabled track cannot be seen on the black theme
        Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(disabledCheckedTrackColor = MaterialTheme.colorScheme.outline))
    },
)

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
