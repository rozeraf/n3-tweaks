package io.github.rozeraf.n3tweaks

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Games(this).schedule()
        setContent { AppTheme { App(resumes) } }
    }

    private var resumes by mutableIntStateOf(0)

    // the user may come back from installing Shizuku or from its settings
    override fun onResume() {
        super.onResume()
        resumes++
    }
}

private enum class Tab(val title: Int, val icon: Int) {
    BATTERY(R.string.tab_battery, R.drawable.ic_battery),
    MEMORY(R.string.tab_memory, R.drawable.ic_memory),
    GAMES(R.string.tab_games, R.drawable.ic_games),
    SYSTEM(R.string.tab_system, R.drawable.ic_system),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(resumes: Int) {
    var tab by rememberSaveable { mutableStateOf(Tab.BATTERY) }
    var refresh by remember { mutableIntStateOf(0) }
    var about by rememberSaveable { mutableStateOf(false) }
    val state = shizukuState(resumes)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(tab.title), fontFamily = DotFont) },
                actions = {
                    IconButton(onClick = { about = true }) { Icon(Icons.Outlined.Info, stringResource(R.string.about)) }
                    if (state == Sh.State.READY) {
                        IconButton(onClick = { refresh++ }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh)) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = it == tab,
                        onClick = { tab = it },
                        icon = { Icon(painterResource(it.icon), null) },
                        label = { Text(stringResource(it.title)) },
                    )
                }
            }
        },
    ) { pad ->
        if (state != Sh.State.READY) {
            ShizukuGate(state, resumes, Modifier.padding(pad))
        } else {
            when (tab) {
                Tab.BATTERY -> BatteryScreen(pad, refresh)
                Tab.MEMORY -> MemoryScreen(pad, refresh)
                Tab.GAMES -> GamesScreen(pad, refresh)
                Tab.SYSTEM -> SystemScreen(pad, refresh)
            }
        }
    }
    if (about) AboutSheet { about = false }
}

@Composable
private fun shizukuState(resumes: Int): Sh.State {
    var state by remember(resumes) { mutableStateOf(Sh.state()) }
    DisposableEffect(resumes) {
        val received = Shizuku.OnBinderReceivedListener { state = Sh.state() }
        val dead = Shizuku.OnBinderDeadListener { state = Sh.State.NO_SERVICE }
        val permission = Shizuku.OnRequestPermissionResultListener { _, r ->
            state = if (r == PackageManager.PERMISSION_GRANTED) Sh.State.READY else Sh.State.NO_PERMISSION
        }
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(permission)
        onDispose {
            Shizuku.removeBinderReceivedListener(received)
            Shizuku.removeBinderDeadListener(dead)
            Shizuku.removeRequestPermissionResultListener(permission)
        }
    }
    return state
}

@Composable
private fun ShizukuGate(state: Sh.State, resumes: Int, modifier: Modifier) {
    val ctx = LocalContext.current
    val installed = remember(resumes) { appInfo(ctx, SHIZUKU) != null }
    // true after "deny and don't ask again": a new request would do nothing
    val denied = remember(resumes, state) {
        state == Sh.State.NO_PERMISSION && runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
    }
    val (title, text) = when {
        !installed -> R.string.sz_missing to R.string.sz_missing_text
        denied -> R.string.sz_permission to R.string.sz_denied_text
        state == Sh.State.NO_PERMISSION -> R.string.sz_permission to R.string.sz_permission_text
        else -> R.string.sz_stopped to R.string.sz_stopped_text
    }
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(text))
        if (!installed) {
            Button(onClick = { openLink(ctx, "https://shizuku.rikka.app/download/") }) { Text(stringResource(R.string.sz_site)) }
            OutlinedButton(onClick = { openLink(ctx, "https://github.com/thedjchi/Shizuku/releases") }) { Text(stringResource(R.string.sz_fork)) }
        } else if (state == Sh.State.NO_PERMISSION && !denied) {
            Button(onClick = { Shizuku.requestPermission(0) }) { Text(stringResource(R.string.sz_allow)) }
        } else {
            Button(onClick = { ctx.packageManager.getLaunchIntentForPackage(SHIZUKU)?.let(ctx::startActivity) }) {
                Text(stringResource(R.string.sz_open))
            }
        }
    }
}
