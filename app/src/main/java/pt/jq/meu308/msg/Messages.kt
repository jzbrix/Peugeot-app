package pt.jq.meu308.msg

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import pt.jq.meu308.data.Store
import java.util.Locale

/** Uma mensagem recebida. */
data class Msg(val sender: String, val text: String, val time: Long, val mine: Boolean = false)

/** Conversa (uma notificação de SMS ou WhatsApp). Só fica em memória: nada é gravado. */
data class Conversation(
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val isGroup: Boolean,
    val messages: List<Msg>,
    val updated: Long,
    val reply: NotificationCompat.Action?,
    val unread: Boolean,
    val spoken: Boolean = false,
)

object Messages {
    private val WHATSAPP = mapOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business")
    private val SMS_APPS = setOf(
        "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms",
        "com.android.messaging", "com.miui.mms", "com.oneplus.mms", "com.motorola.messaging",
    )

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations

    fun hasAccess(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    private fun appName(ctx: Context, pkg: String): String? {
        WHATSAPP[pkg]?.let { return it }
        val defSms = try { Telephony.Sms.getDefaultSmsPackage(ctx) } catch (_: Exception) { null }
        return if (pkg in SMS_APPS || pkg == defSms) "SMS" else null
    }

    fun onPosted(ctx: Context, sbn: StatusBarNotification) {
        val app = appName(ctx, sbn.packageName) ?: return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val extras = n.extras
        val msgs: List<Msg>
        val title: String
        val group: Boolean
        if (style != null && style.messages.isNotEmpty()) {
            val me = style.user.name?.toString()
            msgs = style.messages.mapNotNull { m ->
                val text = m.text?.toString() ?: return@mapNotNull null
                val who = m.person?.name?.toString()
                val mine = m.person == null || (me != null && who == me)
                Msg(who ?: "Eu", text, m.timestamp, mine)
            }
            group = style.isGroupConversation
            title = style.conversationTitle?.toString()
                ?: msgs.lastOrNull { !it.mine }?.sender
                ?: extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString() ?: app
        } else {
            if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
            val t = extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString() ?: return
            val body = extras.getCharSequence(NotificationCompat.EXTRA_TEXT)?.toString() ?: return
            title = t; group = false
            msgs = listOf(Msg(t, body, sbn.postTime))
        }
        if (msgs.isEmpty()) return

        var reply: NotificationCompat.Action? = null
        for (i in 0 until NotificationCompat.getActionCount(n)) {
            val a = NotificationCompat.getAction(n, i) ?: continue
            val inputs = a.remoteInputs ?: continue
            if (inputs.any { it.allowFreeFormInput }) {
                if (reply == null || a.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY) reply = a
            }
        }

        val key = sbn.packageName + "|" + title
        val old = _conversations.value.firstOrNull { it.key == key }
        val lastSeen = old?.messages?.maxOfOrNull { it.time } ?: 0L
        val fresh = msgs.filter { !it.mine && it.time > lastSeen }
        if (fresh.isEmpty() && old != null) {
            // Notificação atualizada sem mensagens novas: guarda só a ação de resposta mais recente.
            if (reply != null) update(old.copy(reply = reply))
            return
        }
        val connected = Store.status.value.connected
        val speak = Store.readAloud && connected && fresh.isNotEmpty() && !pt.jq.meu308.bt.CarLinkService.inCall
        val conv = Conversation(key, sbn.packageName, app, title, group, msgs.takeLast(6),
            msgs.maxOf { it.time }, reply ?: old?.reply, unread = true, spoken = speak)
        update(conv)
        Store.log("Mensagem de $title ($app)" + when {
            !connected -> " — carro não ligado, só guardada"
            speak -> " — aviso mostrado e lida em voz alta"
            else -> " — aviso mostrado"
        } + if (connected && conv.reply == null) " (esta app não deixa responder pela notificação)" else "")

        if (speak) Speaker.say(ctx, spokenText(conv))
        if (connected) pt.jq.meu308.bt.CarLinkService.newMessage(conv)
    }

    fun onRemoved(sbn: StatusBarNotification) {
        // Lida noutro lado: deixa de estar por ler.
        _conversations.value = _conversations.value.map {
            if (it.pkg == sbn.packageName && it.unread) it.copy(unread = false) else it
        }
    }

    private fun update(c: Conversation) {
        _conversations.value = (listOf(c) + _conversations.value.filter { it.key != c.key })
            .sortedByDescending { it.updated }.take(20)
    }

    fun markRead(c: Conversation) = update(c.copy(unread = false))

    /** Texto para ler em voz alta: as últimas mensagens recebidas da conversa. */
    fun spokenText(c: Conversation): String {
        val lines = c.messages.filter { !it.mine }.takeLast(3).joinToString(". ") { m ->
            if (c.isGroup) "${m.sender} diz: ${m.text}" else m.text
        }
        return "Mensagem de ${c.title}, no ${c.app}. $lines"
    }

    /** Responde através da ação "Responder" da notificação, como o Android Auto. */
    fun reply(ctx: Context, c: Conversation, text: String): Boolean {
        val a = c.reply ?: return false
        val inputs = a.remoteInputs ?: return false
        return try {
            val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            val b = Bundle()
            inputs.forEach { b.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(inputs, intent, b)
            a.actionIntent?.send(ctx, 0, intent) ?: return false
            update(c.copy(
                messages = (c.messages + Msg("Eu", text, System.currentTimeMillis(), mine = true)).takeLast(6),
                unread = false,
            ))
            true
        } catch (e: Exception) {
            Store.log("Falhou a resposta a ${c.title}: ${e.message}")
            false
        }
    }
}

/** Recebe as notificações do telemóvel (precisa de "Acesso a notificações"). */
class MessageListener : NotificationListenerService() {
    override fun onCreate() { super.onCreate(); Store.init(this) }
    override fun onListenerConnected() { Store.log("Leitura de mensagens: acesso ativo") }
    override fun onListenerDisconnected() { Store.log("Leitura de mensagens: o Android desligou o acesso") }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try { Messages.onPosted(this, sbn) } catch (e: Exception) { Store.log("Mensagens: ${e.message}") }
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        try { Messages.onRemoved(sbn) } catch (_: Exception) {}
    }
}

/**
 * Fala em português. Três saídas possíveis (Definições → Modo carro):
 *  - "call": pelo canal das chamadas (Bluetooth mãos-livres). O rádio do carro toca-o sempre,
 *    seja qual for a fonte, e corta a música enquanto fala — como numa chamada.
 *  - "phone": pela coluna do telemóvel (como o Waze).
 *  - "media": pelo Bluetooth de música (só se ouve com a fonte "Bluetooth" no rádio).
 */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val queue = ArrayDeque<Triple<String, (() -> Unit)?, Boolean>>()
    /** A fala atual não pode usar o canal de chamada (ex.: antes de ligar a alguém). */
    private var currentNoCall = false
    private var current: (() -> Unit)? = null
    /** Mantém o canal de chamada aberto entre falas (durante uma conversa por voz). */
    private var held = false
    private var busy = false
    private var player: android.media.MediaPlayer? = null
    private var counter = 0
    private var focus: AudioFocusRequest? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var app: Context

    /** Fala o texto; [onDone] é chamado quando acabou de falar (ou se não foi possível). */
    fun say(ctx: Context, text: String, onDone: (() -> Unit)? = null, test: Boolean = false, noCall: Boolean = false) {
        app = ctx.applicationContext
        // Sem carro ligado nunca fala (só o botão "Testar a voz").
        if (!test && !Store.status.value.connected) { Store.log("Voz: carro desligado, não falo"); return }
        if (pt.jq.meu308.bt.CarLinkService.inCall) { onDone?.let { main.post(it) }; return } // nunca falar por cima de uma chamada
        queue.addLast(Triple(text, onDone, noCall))
        if (tts == null) {
            tts = TextToSpeech(app) { st ->
                ready = st == TextToSpeech.SUCCESS
                if (!ready) {
                    Store.log("Voz: o motor de texto para voz não arrancou")
                    val cbs = queue.mapNotNull { it.second }; queue.clear(); cbs.forEach { main.post(it) }
                    return@TextToSpeech
                }
                val r = tts?.setLanguage(Locale("pt", "PT")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (r < 0 && (tts?.setLanguage(Locale("pt")) ?: -1) < 0)
                    Store.log("Voz: não há voz em português instalada (Definições → Sistema → Idioma → Texto para voz)")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { main.post { play(java.io.File(app.cacheDir, "$id.wav")) } }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { main.post { finishOne() } }
                })
                main.post { next() }
            }
        } else if (ready) main.post { next() }
    }

    private fun next() {
        if (busy || !ready) return
        val (text, cb, nc) = queue.removeFirstOrNull() ?: run { if (!held) release(); return }
        currentNoCall = nc
        busy = true
        current = cb
        val id = "fala${counter++ % 4}"
        val f = java.io.File(app.cacheDir, "$id.wav")
        tts?.synthesizeToFile(text, Bundle(), f, id)
    }

    private val am get() = app.getSystemService(AudioManager::class.java)

    private fun play(f: java.io.File) {
        val out = if (currentNoCall && Store.voiceOutput == "call") "phone" else Store.voiceOutput
        when (out) {
            "call" -> if (callAudio || startCallAudio()) whenCallReady { startPlayer(f, AudioAttributes.USAGE_VOICE_COMMUNICATION, null) }
            else startPlayer(f, AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, speaker())
            "phone" -> startPlayer(f, AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, speaker())
            else -> startPlayer(f, AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, null)
        }
    }

    private fun speaker(): android.media.AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    private var callAudio = false
    private var callAudioSince = 0L

    /**
     * O rádio demora a abrir o canal de chamada (mostra o "100000…" e só depois liga o som):
     * espera que o canal esteja mesmo ligado e mais um pouco, para não se perderem as primeiras palavras.
     */
    @Suppress("DEPRECATION")
    private fun whenCallReady(start: Long = System.currentTimeMillis(), go: () -> Unit) {
        val active = try {
            if (android.os.Build.VERSION.SDK_INT >= 31) am.communicationDevice?.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            else am.isBluetoothScoOn
        } catch (_: Exception) { true }
        val now = System.currentTimeMillis()
        when {
            active && now - callAudioSince >= 2500 -> go()
            now - start > 6000 -> { Store.log("Voz: o canal de chamada demorou a abrir"); go() }
            else -> main.postDelayed({ whenCallReady(start, go) }, 200)
        }
    }

    /** Abre o canal de chamada Bluetooth (SCO) para o carro. */
    @Suppress("DEPRECATION")
    private fun startCallAudio(): Boolean {
        if (callAudio) return true
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                val dev = am.availableCommunicationDevices.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                    ?: run { Store.log("Voz: o carro não aceitou o canal de chamada — vai pela coluna do telemóvel"); return false }
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                if (!am.setCommunicationDevice(dev)) { am.mode = AudioManager.MODE_NORMAL; return false }
            } else {
                if (!am.isBluetoothScoAvailableOffCall) return false
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
            }
            callAudio = true
            callAudioSince = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            Store.log("Voz: ${e.message}"); false
        }
    }

    @Suppress("DEPRECATION")
    private fun stopCallAudio() {
        if (!callAudio) return
        callAudio = false
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
            else { am.isBluetoothScoOn = false; am.stopBluetoothSco() }
            am.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {}
    }

    private fun startPlayer(f: java.io.File, usage: Int, device: android.media.AudioDeviceInfo?) {
        try {
            val attrs = AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            if (focus == null) {
                focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
                am.requestAudioFocus(focus!!)
            }
            player?.release()
            player = android.media.MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(f.absolutePath)
                if (device != null && android.os.Build.VERSION.SDK_INT >= 28) setPreferredDevice(device)
                setOnCompletionListener { finishOne() }
                setOnErrorListener { _, _, _ -> finishOne(); true }
                prepare()
                start()
            }
        } catch (e: Exception) {
            Store.log("Voz: não consegui tocar (${e.message})"); finishOne()
        }
    }

    private fun finishOne() {
        player?.release(); player = null
        busy = false
        val cb = current; current = null
        if (queue.isEmpty() && !held) main.postDelayed({ if (!busy && queue.isEmpty() && !held) release() }, 400)
        next()
        cb?.invoke()
    }

    /** Início/fim de uma conversa por voz: o canal de chamada fica aberto para ouvir pelo microfone do carro. */
    fun hold(ctx: Context, on: Boolean) {
        app = ctx.applicationContext
        held = on
        if (on) { if (Store.voiceOutput == "call") startCallAudio() }
        else if (!busy && queue.isEmpty()) release()
    }

    /** Fluxo de áudio para o bip antes de ouvir. */
    val beepStream get() = if (callAudio) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC

    private fun release() {
        stopCallAudio()
        focus?.let { am.abandonAudioFocusRequest(it) }
        focus = null
    }

    fun stop() {
        if (!::app.isInitialized) return
        main.post {
            queue.clear(); tts?.stop()
            player?.release(); player = null; busy = false; current = null
            held = false
            release()
        }
    }
}
