package pt.jq.meu308

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import pt.jq.meu308.bt.CarLinkService
import pt.jq.meu308.data.Store
import pt.jq.meu308.protocol.Trip
import pt.jq.meu308.ui.FuelScreen
import pt.jq.meu308.ui.HomeScreen
import pt.jq.meu308.ui.Meu308Theme
import pt.jq.meu308.ui.MoreScreen
import pt.jq.meu308.ui.Palette
import pt.jq.meu308.ui.TripDetail
import pt.jq.meu308.ui.TripsScreen

class MainActivity : ComponentActivity() {

    private val startTab = mutableIntStateOf(0)

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startServiceIfAllowed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Palette.Asfalto.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Palette.Painel.toArgb()),
        )
        super.onCreate(savedInstanceState)
        Store.init(this)
        val created = System.currentTimeMillis()
        lifecycleScope.launch {
            Store.closeEvent.collect { t -> if (t > created) finishAndRemoveTask() }
        }
        handleIntent(intent)
        setContent { Meu308Theme { AppRoot(startTab.intValue) } }
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) startServiceIfAllowed() else permLauncher.launch(needed.toTypedArray())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getStringExtra(EXTRA_TAB) == "fuel") startTab.intValue = 2
    }

    private fun startServiceIfAllowed() {
        val ok = Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (ok) CarLinkService.start(this) else Store.log("Permissão Bluetooth recusada")
    }

    companion object { const val EXTRA_TAB = "tab" }
}

@Composable
private fun AppRoot(requestedTab: Int) {
    var tab by rememberSaveable(requestedTab) { mutableIntStateOf(requestedTab) }
    var openTrip by remember { mutableStateOf<Trip?>(null) }

    openTrip?.let { t -> TripDetail(t) { openTrip = null }; return }

    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = Palette.Asfalto, indicatorColor = Palette.Ambar,
        selectedTextColor = Palette.Giz, unselectedIconColor = Palette.Nevoa, unselectedTextColor = Palette.Nevoa,
    )
    Scaffold(
        containerColor = Palette.Asfalto,
        bottomBar = {
            NavigationBar(containerColor = Palette.Painel) {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.Home, null) }, label = { Text("Carro") }, colors = itemColors)
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(painterResource(R.drawable.ic_route), null) }, label = { Text("Viagens") }, colors = itemColors)
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(painterResource(R.drawable.ic_fuel), null) }, label = { Text("Combustível") }, colors = itemColors)
                NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Filled.Settings, null) }, label = { Text("Definições") }, colors = itemColors)
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                0 -> HomeScreen(openTrip = { openTrip = it }, goMore = { tab = 3 })
                1 -> TripsScreen(openTrip = { openTrip = it })
                2 -> FuelScreen()
                else -> MoreScreen()
            }
        }
    }
}
