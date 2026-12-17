package io.github.rozeraf.n3tweaks

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

private const val PROFILE = "github.com/rozeraf"
private const val REPO = "$PROFILE/n3-tweaks"

fun openLink(ctx: Context, url: String) {
    // fails only when there is no browser
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty() }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 8.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            val inset = Modifier.padding(horizontal = 16.dp)
            Text(stringResource(R.string.app_name), inset, style = MaterialTheme.typography.headlineMedium, fontFamily = DotFont)
            Text(
                stringResource(R.string.about_version, version),
                inset.padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(stringResource(R.string.about_dev), "rozeraf", onClick = { openLink(ctx, "https://$PROFILE") })
            Row(stringResource(R.string.about_source), REPO, onClick = { openLink(ctx, "https://$REPO") })
            Row(stringResource(R.string.about_changes), null, onClick = { openLink(ctx, "https://$REPO/releases") })
            Row(stringResource(R.string.about_issue), stringResource(R.string.about_issue_note), onClick = { openLink(ctx, "https://$REPO/issues") })
            Row(stringResource(R.string.about_license), stringResource(R.string.about_license_note), onClick = { openLink(ctx, "https://$REPO/blob/main/LICENSE") })
            Row(stringResource(R.string.about_libs), stringResource(R.string.about_libs_note))
            Text(
                stringResource(R.string.about_note),
                inset.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
