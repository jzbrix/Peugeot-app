package pt.jq.meu308

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pt.jq.meu308.data.Store
import pt.jq.meu308.msg.Messages
import pt.jq.meu308.ui.Meu308Theme
import pt.jq.meu308.ui.Nav
import pt.jq.meu308.ui.Palette
import pt.jq.meu308.ui.fmtNum
import pt.jq.meu308.ui.fmtTime

/** Painel pequeno do Modo carro (aberto pelo botão flutuante), no fundo do ecrã, com o Waze visível. */
class QuickPanelActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        val created = System.currentTimeMillis()
        lifecycleScope.launch { Store.closeEvent.collect { t -> if (t > created) finish() } }
        setContent {
            Meu308Theme {
                Surface(color = Color.Transparent, contentColor = Palette.Giz, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Panel()
                }
            }
        }
    }

    /** Tocar fora do painel (no Waze) fecha-o. */
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.action == android.view.MotionEvent.ACTION_OUTSIDE) { finish(); return true }
        return super.onTouchEvent(event)
    }

    override fun onResume() { super.onResume(); pt.jq.meu308.bt.CarLinkService.bubbleHidden(true) }
    override fun onPause() { super.onPause(); pt.jq.meu308.bt.CarLinkService.bubbleHidden(false) }

    private fun openFull(action: String? = null) {
        val i = Intent(this, CarModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (action != null) i.putExtra(CarModeActivity.EXTRA_CONV, "").putExtra(CarModeActivity.EXTRA_ACTION, action)
        startActivity(i); finish()
    }

    @Composable
    private fun Panel() {
        val trips by Store.trips.collectAsState()
        val convs by Messages.conversations.collectAsState()
        val last = trips.maxByOrNull { it.endDate }
        val now = System.currentTimeMillis()
        val unread = convs.filter { it.unread && it.updated >= Store.connectedAt && now - it.updated < 3 * 3600_000L }.take(2)

        Column(
            Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(24.dp)).background(Palette.Painel)
                .border(2.dp, Palette.Ambar, RoundedCornerShape(24.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Modo carro", style = MaterialTheme.typography.titleLarge, color = Palette.Giz)
                Spacer(Modifier.width(12.dp))
                if (last != null) Text("${last.fuelLevel}%  ·  ${fmtNum(last.fuelAutonomy.toDouble())} km",
                    color = Palette.Nevoa, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                else Spacer(Modifier.weight(1f))
                IconButton({ finish() }) { Icon(Icons.Filled.Close, "Fechar", tint = Palette.Giz) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("Casa", rememberVectorPainter(Icons.Filled.Home), Palette.Ambar, Palette.Asfalto) { Nav.navigateHome(this@QuickPanelActivity); finish() }
                Tile(Nav.appName, painterResource(R.drawable.ic_route), Palette.PainelAlto, Palette.Giz) { Nav.openNavApp(this@QuickPanelActivity); finish() }
                Tile("Música", rememberVectorPainter(Icons.Filled.PlayArrow), Palette.PainelAlto, Palette.Giz) { Nav.openMusic(this@QuickPanelActivity); finish() }
                Tile("Telefonar", rememberVectorPainter(Icons.Filled.Call), Palette.PainelAlto, Palette.Giz) { openFull("contacts") }
            }
            unread.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Asfalto).clickable {
                        startActivity(Intent(this@QuickPanelActivity, VoiceActivity::class.java)
                            .putExtra(CarModeActivity.EXTRA_CONV, c.key).putExtra(CarModeActivity.EXTRA_ACTION, "read")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Palette.Ambar))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${c.title}  ·  ${c.app}", style = MaterialTheme.typography.titleMedium, color = Palette.Giz,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.messages.lastOrNull { !it.mine }?.text ?: "", color = Palette.Nevoa,
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(fmtTime(c.updated / 1000), color = Palette.Nevoa, style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton({ openFull() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Abrir o Modo carro completo", color = Palette.Ambar)
            }
        }
    }

    @Composable
    private fun RowScope.Tile(label: String, icon: Painter, bg: Color, fg: Color, onClick: () -> Unit) {
        Column(
            Modifier.weight(1f).height(88.dp).clip(RoundedCornerShape(18.dp)).background(bg).clickable(onClick = onClick),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
