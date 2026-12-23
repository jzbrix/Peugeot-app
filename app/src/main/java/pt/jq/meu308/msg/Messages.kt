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

/** Fala em português pelas colunas (pelo Bluetooth do carro), baixando a música. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = mutableListOf<String>()
    private var focus: AudioFocusRequest? = null
    private var counter = 0

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    fun say(ctx: Context, text: String) {
        if (pt.jq.meu308.bt.CarLinkService.inCall) return // nunca falar por cima de uma chamada
        val app = ctx.applicationContext
        if (tts == null) {
            tts = TextToSpeech(app) { st ->
                ready = st == TextToSpeech.SUCCESS
                if (!ready) Store.log("Voz: o motor de texto para voz não arrancou")
                if (ready) {
                    val r = tts?.setLanguage(Locale("pt", "PT")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    if (r < 0) {
                        val r2 = tts?.setLanguage(Locale("pt")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                        if (r2 < 0) Store.log("Voz: não há voz em português instalada (Definições → Sistema → Idioma → Texto para voz)")
                    }
                    tts?.setAudioAttributes(attrs)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { if (tts?.isSpeaking != true) release(app) }
                        @Deprecated("Deprecated in Java") override fun onError(id: String?) { release(app) }
                    })
                    pending.forEach { speak(app, it) }
                }
                pending.clear()
            }
        }
        if (ready) speak(app, text) else pending.add(text)
    }

    private fun speak(ctx: Context, text: String) {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (focus == null) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
            am.requestAudioFocus(focus!!)
        }
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "m${counter++}")
    }

    private fun release(ctx: Context) {
        focus?.let { ctx.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
    }

    fun stop() { tts?.stop() }
}
