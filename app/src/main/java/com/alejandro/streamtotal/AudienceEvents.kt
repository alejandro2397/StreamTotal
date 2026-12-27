package com.alejandro.streamtotal

import android.content.SharedPreferences
import java.net.URI
import java.util.Locale
import org.json.JSONObject

internal data class AlertOptions(
    val enabled: Boolean = false,
    val music: Boolean = true,
    val readSupport: Boolean = true,
    val readChat: Boolean = false,
    val commandOnly: Boolean = true,
    val showChat: Boolean = false,
    val headphones: Boolean = false,
    val bottom: Boolean = false,
    val volume: Int = 70,
    val blocked: String = "",
    val youtube: String = "",
    val googleKey: String = "",
    val facebook: String = "",
    val pageToken: String = "",
    val elements: String = "",
    val gameChat: Boolean = false,
    val corner: Int = 0,
    val chatSeconds: Int = 5,
    val checkVideo: Boolean = false,
    val silentChat: Boolean = false,
    val thankNamed: Boolean = false,
    val thankTotals: Boolean = false,
    val likeMusic: Boolean = true
) {
    fun save(p: SharedPreferences) {
        p.edit().putBoolean("alerts", enabled).putBoolean("jingle", music)
            .putBoolean("readSupport", readSupport).putBoolean("readChat", readChat)
            .putBoolean("command", commandOnly).putBoolean("chatOnScreen", showChat)
            .putBoolean("monitor", headphones).putBoolean("alertBottom", bottom)
            .putInt("alertVolume", volume).putString("blocked", blocked)
            .putString("ytVideo", youtube).putString("ytData", googleKey)
            .putString("fbVideo", facebook).putString("fbRead", pageToken)
            .putString("seTips", elements).putBoolean("gameChat",gameChat)
            .putInt("chatCorner",corner).putInt("chatSeconds",chatSeconds).putBoolean("checkVideo",checkVideo)
            .putBoolean("silentChat",silentChat)
            .putBoolean("thankNamed",thankNamed).putBoolean("thankTotals",thankTotals)
            .putBoolean("likeMusic",likeMusic).apply()
    }
    override fun toString() = "AlertOptions(redacted)"
}

internal fun alertOptions(p: SharedPreferences) = AlertOptions(
    p.getBoolean("alerts", false), p.getBoolean("jingle", true),
    p.getBoolean("readSupport", true), p.getBoolean("readChat", false),
    p.getBoolean("command", true), p.getBoolean("chatOnScreen", false),
    p.getBoolean("monitor", false), p.getBoolean("alertBottom", false),
    p.getInt("alertVolume", 70).coerceIn(0,100), p.getString("blocked","").orEmpty(),
    p.getString("ytVideo","").orEmpty(), p.getString("ytData","").orEmpty().trim(),
    p.getString("fbVideo","").orEmpty().trim(), p.getString("fbRead","").orEmpty().trim(),
    p.getString("seTips","").orEmpty().trim(),
    p.getBoolean("gameChat", false), p.getInt("chatCorner",0).coerceIn(0,3),
    p.getInt("chatSeconds",5).coerceIn(3,8), p.getBoolean("checkVideo",false), p.getBoolean("silentChat",false),
    p.getBoolean("thankNamed",false), p.getBoolean("thankTotals",false), p.getBoolean("likeMusic",true)
)

internal fun videoId(value: String): String? {
    val id = Regex("[a-zA-Z0-9_-]{11}")
    val s = value.trim()
    if (id.matches(s)) return s
    val uri = runCatching { URI(s) }.getOrNull() ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val parts = uri.path.orEmpty().trim('/').split('/')
    val result = when {
        host == "youtu.be" -> parts.firstOrNull()
        host == "youtube.com" || host.endsWith(".youtube.com") ->
            if (parts.first() in listOf("live", "embed", "shorts")) parts.getOrNull(1)
            else uri.query?.split('&')?.find { it.startsWith("v=") }?.substringAfter('=')
        else -> null
    }
    return result?.takeIf { id.matches(it) }
}

internal enum class LikeThanks { NAMED, TOTAL }

// A count is anonymous. The first sample after each break establishes a new baseline.
internal class LikeProgress {
    private var previous: Long? = null
    private var high = 0L
    private var sequence = 0L
    fun sample(total: Long?): AudienceEvent? {
        val last = previous
        previous = total
        if (total == null) return null
        val increased = last != null && total > last && total > high
        high = maxOf(high,total)
        if (!increased) return null
        val words = if (total - requireNotNull(last) == 1L) "¡Gracias por tu like!" else "¡Gracias por sus likes!"
        return AudienceEvent("total:${++sequence}", "Me gusta", "YouTube", words, thanks = LikeThanks.TOTAL)
    }
}

internal data class AudienceEvent(
    val id: String, val kind: String, val author: String, val message: String,
    val amount: String = "", val support: Boolean = false,
    val allowSpeech: Boolean = true, val queuedAt: Long = 0L,
    val chatAuthorId: String = "", val thanks: LikeThanks? = null
) {
    fun words(): String = when {
        thanks == LikeThanks.NAMED -> "${author.removePrefix("@")}, gracias por tu like."
        thanks == LikeThanks.TOTAL -> message
        !support -> "$author dice. $message"
        kind == "Regalo de YouTube" -> "Gracias, $author, por tu regalo. $message"
        kind == "Membresías regaladas" -> "Gracias, $author, por regalar $amount."
        amount.isNotBlank() -> "Gracias, $author, por tu aporte de $amount. $message"
        else -> "Gracias por tu apoyo, $author. $message"
    }
}

internal fun youtubeEvent(item: JSONObject): AudienceEvent? {
    val snippet = item.optJSONObject("snippet") ?: return null
    val id = item.optString("id").takeIf { it.isNotBlank() } ?: return null
    val sender = item.optJSONObject("authorDetails")?.optString("displayName").orEmpty()
    val type = snippet.optString("type")
    val paid = snippet.optJSONObject(if (type == "superChatEvent") "superChatDetails" else "superStickerDetails")
    return when (type) {
        "textMessageEvent" -> AudienceEvent("yt:$id", "YouTube", sender,
            snippet.optJSONObject("textMessageDetails")?.optString("messageText") ?: snippet.optString("displayMessage"),
            chatAuthorId = snippet.optString("authorChannelId").ifBlank { item.optJSONObject("authorDetails")?.optString("channelId").orEmpty() })
        "superChatEvent", "superStickerEvent" -> if (paid == null) null else
            AudienceEvent("yt:$id", if (type == "superChatEvent") "Super Chat" else "Super Sticker",
                sender, paid.optString("userComment"), paid.optString("amountDisplayString"), true)
        "giftEvent" -> {
            val gift = snippet.optJSONObject("giftDetails") ?: return null
            val count = gift.optInt("comboCount", 1).coerceAtLeast(1)
            val name = gift.optString("giftName").ifBlank { gift.optString("altText") }
            val jewels = gift.optLong("jewelsAmount")
            AudienceEvent("yt:$id", "Regalo de YouTube", sender,
                if (count > 1) "$name × $count" else name,
                if (jewels > 0) "$jewels joyas" else "", true)
        }
        "membershipGiftingEvent" -> {
            val count = snippet.optJSONObject("membershipGiftingDetails")?.optInt("giftMembershipsCount") ?: return null
            if (count < 1) return null
            AudienceEvent("yt:$id", "Membresías regaladas", sender, "",
                if (count == 1) "1 membresía" else "$count membresías", true)
        }
        "newSponsorEvent", "memberMilestoneChatEvent" ->
            AudienceEvent("yt:$id", "Miembro de YouTube",
                sender, snippet.optJSONObject("memberMilestoneChatDetails")?.optString("userComment").orEmpty(), support = true)
        else -> null
    }
}

internal fun facebookEvent(row: JSONObject): AudienceEvent? {
    val id = row.optString("id")
    if (id.isBlank() || row.optString("message").isBlank()) return null
    return AudienceEvent("fb:$id", "Facebook", row.optJSONObject("from")?.optString("name").orEmpty(), row.optString("message"))
}

internal fun elementsEvent(row: JSONObject): AudienceEvent? {
    if (row.optString("type") != "message" || row.optString("topic") != "channel.tips") return null
    val data = row.optJSONObject("data") ?: return null
    if (data.optString("approved") != "allowed" || data.optString("status") != "success") return null
    val id = data.optString("_id")
    val tip = data.optJSONObject("donation") ?: return null
    val amount = tip.optDouble("amount")
    val currency = tip.optString("currency").uppercase(Locale.ROOT)
    if (id.isBlank() || !amount.isFinite() || amount <= 0 || !currency.matches(Regex("[A-Z]{3}"))) return null
    return AudienceEvent("se:$id", "Aporte · StreamElements",
        tip.optJSONObject("user")?.optString("username").orEmpty(), tip.optString("message"),
        String.format(Locale.US, "%.2f %s", amount, currency), true)
}

// Only providers create paid events. Neither chat text nor a nickname can upgrade a message.
internal class AlertQueue(private val options: AlertOptions, private val clock: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private val recent = linkedSetOf<String>()
    private val pending = mutableListOf<AudienceEvent>()
    private val thanked = linkedSetOf<String>()
    private var lastNamed: Long? = null
    private val blocked = options.blocked.lowercase(Locale.ROOT).split(',').map { it.trim() }.filter { it.isNotEmpty() }
    private val spam = Regex("""(?i)https?://|www\.|\S+@\S+\.|\d(?:[\s()-]*\d){7,}|(.)\1{8,}""")
    private val whitespace = Regex("""[\s\p{C}]+""")
    private fun clean(s: String, max: Int) = s.take(500).replace(whitespace," ").trim().take(max).trimEnd { it.isHighSurrogate() }
    private fun unsafe(s: String) = spam.containsMatchIn(s) || blocked.any { s.contains(it, true) }
    fun remove(id: String) { pending.removeAll { it.id == id } }
    fun clear() = pending.clear()
    private fun expire() {
        val now = clock()
        pending.removeAll { !it.support && now - it.queuedAt >= 15_000L }
    }
    fun next(): AudienceEvent? {
        expire()
        return pending.removeFirstOrNull()
    }
    fun add(event: AudienceEvent): Boolean {
        if (!recent.add(event.id)) return false
        if (recent.size > 1000) recent.remove(recent.first())
        val sender = clean(event.author, 30).takeUnless { it.isBlank() || unsafe(it) } ?: "Alguien"
        var body = clean(event.message, 145)
        if (unsafe(body)) body = ""
        expire()
        // Only an exact opt-in command from a YouTube chat author supplies a name.
        // Never associate an anonymous change in the counter with a recent chatter.
        val named = options.thankNamed && event.kind == "YouTube" && event.id.startsWith("yt:") &&
            !event.support && body.equals("!like",true)
        if (named || event.thanks == LikeThanks.TOTAL) {
            if (pending.size >= 20 || pending.count { !it.support } >= 4) return false
            val now = clock()
            if (named) {
                val authorId = event.chatAuthorId
                if (sender == "Alguien" || sender.removePrefix("@").isBlank() ||
                    authorId.isBlank() || authorId == "null" || !thanked.add(authorId)) return false
                if (thanked.size > 2000) thanked.remove(thanked.first())
                lastNamed = now
                pending.removeAll { it.thanks == LikeThanks.TOTAL }
                pending.add(event.copy(author = sender, message = "¡Gracias por tu like!",
                    kind = "Saludo · !like", thanks = LikeThanks.NAMED, chatAuthorId = "", queuedAt = now))
            } else {
                if (!options.thankTotals || lastNamed?.let { now - it < 25_000L } == true) return false
                pending.add(event.copy(queuedAt = now))
            }
            return true
        }
        val byVoice = body.startsWith("!voz ", true)
        val speak = event.support || !options.commandOnly || byVoice
        if (!event.support) {
            if (!options.readChat && !options.showChat && !options.gameChat) return false
            if (!speak && !(options.silentChat && (options.gameChat || options.showChat))) return false
            if (byVoice) body = body.drop(5).trim()
            if (body.isBlank() || pending.count { !it.support } >= 4 || pending.any { !it.support && it.message.equals(body, true) }) return false
        }
        val safe = event.copy(author = sender, message = body, amount = clean(event.amount, 28),
            allowSpeech = speak, queuedAt = clock(), chatAuthorId = "")
        if (pending.size >= 20) {
            val index = pending.indexOfLast { !it.support }
            if (!event.support || index < 0) return false
            pending.removeAt(index)
        }
        if (safe.support) pending.add(pending.count { it.support }, safe) else pending.add(safe)
        return true
    }
}
