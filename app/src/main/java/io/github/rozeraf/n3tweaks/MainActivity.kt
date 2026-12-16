package io.github.rozeraf.n3tweaks

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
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
import androidx.compose.ui.unit.dp
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Games(this).schedule()
        setContent {
            val ctx = LocalContext.current
            MaterialTheme(if (isSystemInDarkTheme()) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)) { App() }
        }
    }
}

private enum class Tab(val title: String, val icon: Int) {
    BATTERY("Батарея", R.drawable.ic_battery),
    MEMORY("Память", R.drawable.ic_memory),
    GAMES("Игры", R.drawable.ic_games),
    SYSTEM("Система", R.drawable.ic_system),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App() {
    var tab by rememberSaveable { mutableStateOf(Tab.BATTERY) }
    var refresh by remember { mutableIntStateOf(0) }
    val state = shizukuState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tab.title) },
                actions = { IconButton(onClick = { refresh++ }) { Icon(Icons.Outlined.Refresh, "Обновить") } },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = it == tab,
                        onClick = { tab = it },
                        icon = { Icon(painterResource(it.icon), null) },
                        label = { Text(it.title) },
                    )
                }
            }
        },
    ) { pad ->
        if (state != Sh.State.READY) {
            ShizukuGate(state, Modifier.padding(pad))
        } else {
            when (tab) {
                Tab.BATTERY -> BatteryScreen(pad, refresh)
                Tab.MEMORY -> MemoryScreen(pad, refresh)
                Tab.GAMES -> GamesScreen(pad, refresh)
                Tab.SYSTEM -> SystemScreen(pad, refresh)
            }
        }
    }
}

@Composable
private fun shizukuState(): Sh.State {
    var state by remember { mutableStateOf(Sh.state()) }
    DisposableEffect(Unit) {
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
private fun ShizukuGate(state: Sh.State, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state == Sh.State.NO_SERVICE) {
            Text("Shizuku не запущен", style = MaterialTheme.typography.headlineSmall)
            Text("Запусти его в приложении Shizuku, этот экран обновится сам.")
        } else {
            Text("Нужно разрешение Shizuku", style = MaterialTheme.typography.headlineSmall)
            Text("Через него приложение читает статистику и меняет настройки без root.")
            Button(onClick = { Shizuku.requestPermission(0) }) { Text("Разрешить") }
        }
    }
}
