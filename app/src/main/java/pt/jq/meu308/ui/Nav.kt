package pt.jq.meu308.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import pt.jq.meu308.data.Store

/** Navegação pela app escolhida nas Definições (Waze por defeito). */
object Nav {
    const val WAZE = "com.waze"
    const val GMAPS = "com.google.android.apps.maps"

    val useWaze get() = Store.navApp == "waze"

    /** A navegação foi aberta nesta ligação ao carro (para voltar a ela depois de uma chamada). */
    @Volatile var navUsed = false
    val appName get() = if (useWaze) "Waze" else "Google Maps"

    fun isInstalled(ctx: Context, pkg: String) =
        try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    private fun start(ctx: Context, i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: Exception) { false }

    /** Começa a navegação até um ponto. */
    fun navigateTo(ctx: Context, p: Geo, label: String? = null) {
        navUsed = true
        if (useWaze) {
            val u = Uri.parse("https://waze.com/ul?ll=${p.lat},${p.lon}&navigate=yes")
            if (!start(ctx, Intent(Intent.ACTION_VIEW, u).setPackage(WAZE))) start(ctx, Intent(Intent.ACTION_VIEW, u))
        } else {
            val u = Uri.parse("google.navigation:q=${p.lat},${p.lon}")
            if (!start(ctx, Intent(Intent.ACTION_VIEW, u).setPackage(GMAPS))) openInMaps(ctx, p, label ?: "Destino")
        }
    }

    fun homeGeo(): Geo? = Store.home.split(",").takeIf { it.size == 2 }?.let {
        val la = it[0].toDoubleOrNull(); val lo = it[1].toDoubleOrNull()
        if (la != null && lo != null) Geo(la, lo) else null
    }

    /** Navegar para casa: a Casa da app, ou a Casa guardada no próprio Waze. */
    fun navigateHome(ctx: Context) {
        navUsed = true
        val h = homeGeo()
        when {
            h != null -> navigateTo(ctx, h, "Casa")
            useWaze -> if (!start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("waze://?favorite=home&navigate=yes")).setPackage(WAZE)))
                Toast.makeText(ctx, "Instale o Waze ou escolha o Google Maps nas Definições.", Toast.LENGTH_LONG).show()
            else -> Toast.makeText(ctx, "Defina a Casa em Definições → Modo carro.", Toast.LENGTH_LONG).show()
        }
    }

    /** Abre a app de navegação sem destino. */
    fun openNavApp(ctx: Context) {
        navUsed = true
        val pkg = if (useWaze) WAZE else GMAPS
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (i == null || !start(ctx, i)) start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
    }

    fun openMusic(ctx: Context) {
        val i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        if (!start(ctx, i)) {
            val spotify = ctx.packageManager.getLaunchIntentForPackage("com.spotify.music")
            if (spotify == null || !start(ctx, spotify)) Toast.makeText(ctx, "Não encontrei uma app de música.", Toast.LENGTH_SHORT).show()
        }
    }

    fun openDialer(ctx: Context) { start(ctx, Intent(Intent.ACTION_DIAL)) }
}
