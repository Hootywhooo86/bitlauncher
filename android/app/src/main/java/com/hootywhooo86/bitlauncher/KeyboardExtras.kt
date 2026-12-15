package com.hootywhooo86.bitlauncher

import android.content.ClipData
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.LruCache

// ======================================================================= emoji

/** The emoji page: what's on each tab, and pixel versions of them. */
object Emoji {
    class Category(val name: String, val icon: String, val list: List<String>)

    /** Single-character emoji get the "show as emoji" mark, so ❤ and ✌ come out in colour, not as text. */
    private fun split(s: String) = s.trim().split(Regex("\\s+")).map { if (it.codePointCount(0, it.length) == 1) it + "\uFE0F" else it }

    /** Tab 0 is your recent ones, filled in from what you use. */
    val CATEGORIES = listOf(
        Category("Recent", "🕘", emptyList()),
        Category("Smileys and people", "😀", split("""
            😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😙 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔
            🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕
            😟 🙁 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 💩
            🤡 👹 👺 👻 👽 👾 🤖 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🙈 🙉 🙊 💋 👋 🤚 🖐 ✋ 🖖 👌 🤏 ✌ 🤞 🤟
            🤘 🤙 👈 👉 👆 👇 ☝ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 ✍ 💅 🤳 💪 🦵 🦶 👂 👃 🧠 👀 👁
            👅 👄 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🙇 🤦 🤷 👮 💂 👷 🤴 👸 👰 🤰
            🎅 🤶 🦸 🦹 🧙 🧚 🧛 🧜 🧝 🧞 🧟 💆 💇 🚶 🏃 💃 🕺 👯 🧖 🧗 👫 👬 👭 💏 💑 👪
        """)),
        Category("Animals and nature", "🐶", split("""
            🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐽 🐸 🐵 🐔 🐧 🐦 🐤 🐣 🐥 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄
            🐝 🐛 🦋 🐌 🐞 🐜 🦟 🦗 🕷 🦂 🐢 🐍 🦎 🦖 🦕 🐙 🦑 🦐 🦞 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆
            🦓 🦍 🐘 🦛 🦏 🐪 🐫 🦒 🦘 🐃 🐂 🐄 🐎 🐖 🐏 🐑 🦙 🐐 🦌 🐕 🐩 🐈 🐓 🦃 🦚 🦜 🦢 🕊 🐇 🦝
            🦨 🦡 🦦 🦥 🐁 🐀 🐿 🦔 🐾 🐉 🐲 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘ 🍀 🎍 🎋 🍃 🍂 🍁 🍄 🐚 🌾 💐 🌷
            🌹 🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌜 🌚 🌕 🌖 🌗 🌘 🌑 🌒 🌓 🌔 🌙 🌎 🌍 🌏 🪐 💫 ⭐ 🌟 ✨ ⚡ ☄
            💥 🔥 🌪 🌈 ☀ 🌤 ⛅ 🌥 ☁ 🌦 🌧 ⛈ 🌩 🌨 ❄ ☃ ⛄ 🌬 💨 💧 💦 ☔ ☂ 🌊 🌫
        """)),
        Category("Food and drink", "🍔", split("""
            🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶 🌽 🥕 🧄 🧅 🥔 🍠 🥐
            🥯 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 🦴 🌭 🍔 🍟 🍕 🥪 🥙 🧆 🌮 🌯 🥗 🥘 🥫 🍝 🍜 🍲
            🍛 🍣 🍱 🥟 🦪 🍤 🍙 🍚 🍘 🍥 🥠 🥮 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🌰 🥜
            🍯 🥛 🍼 ☕ 🍵 🧃 🥤 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🧉 🍾 🧊 🥄 🍴 🍽 🥣 🥡 🥢 🧂
        """)),
        Category("Activities", "⚽", split("""
            ⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🪀 🏓 🏸 🏒 🏑 🥍 🏏 🥅 ⛳ 🪁 🏹 🎣 🤿 🥊 🥋 🎽 🛹 🛷 ⛸ 🥌
            🎿 ⛷ 🏂 🪂 🏋 🤼 🤸 ⛹ 🤺 🤾 🏌 🏇 🧘 🏄 🏊 🤽 🚣 🧗 🚵 🚴 🏆 🥇 🥈 🥉 🏅 🎖 🏵 🎗 🎫 🎟
            🎪 🤹 🎭 🩰 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 🎸 🪕 🎻 🎲 ♟ 🎯 🎳 🎮 🎰 🧩 👾 🕹 🃏 🀄 🎴
        """)),
        Category("Travel and places", "🚗", split("""
            🚗 🚕 🚙 🚌 🚎 🏎 🚓 🚑 🚒 🚐 🚚 🚛 🚜 🦯 🦽 🦼 🛴 🚲 🛵 🏍 🛺 🚨 🚔 🚍 🚘 🚖 🚡 🚠 🚟 🚃
            🚋 🚞 🚝 🚄 🚅 🚈 🚂 🚆 🚇 🚊 🚉 ✈ 🛫 🛬 🛩 💺 🛰 🚀 🛸 🚁 🛶 ⛵ 🚤 🛥 🛳 ⛴ 🚢 ⚓ ⛽ 🚧
            🚦 🚥 🚏 🗺 🗿 🗽 🗼 🏰 🏯 🏟 🎡 🎢 🎠 ⛲ ⛱ 🏖 🏝 🏜 🌋 ⛰ 🏔 🗻 🏕 ⛺ 🏠 🏡 🏘 🏚 🏗 🏭
            🏢 🏬 🏣 🏤 🏥 🏦 🏨 🏪 🏫 🏩 💒 🏛 ⛪ 🕌 🕍 🛕 🕋 ⛩ 🛤 🛣 🗾 🎑 🏞 🌅 🌄 🌠 🎇 🎆 🌇 🌆
            🏙 🌃 🌌 🌉 🌁
        """)),
        Category("Objects", "💡", split("""
            ⌚ 📱 📲 💻 ⌨ 🖥 🖨 🖱 🖲 🕹 🗜 💽 💾 💿 📀 📼 📷 📸 📹 🎥 📽 🎞 📞 ☎ 📟 📠 📺 📻 🎙 🎚
            🎛 🧭 ⏱ ⏲ ⏰ 🕰 ⌛ ⏳ 📡 🔋 🔌 💡 🔦 🕯 🪔 🧯 🛢 💸 💵 💴 💶 💷 💰 💳 💎 ⚖ 🧰 🔧 🔨 ⚒
            🛠 ⛏ 🔩 ⚙ 🧱 ⛓ 🧲 🔫 💣 🧨 🪓 🔪 🗡 ⚔ 🛡 🚬 ⚰ ⚱ 🏺 🔮 📿 🧿 💈 ⚗ 🔭 🔬 🕳 🩹 🩺 💊
            💉 🩸 🧬 🦠 🧫 🧪 🌡 🧹 🧺 🧻 🚽 🚰 🚿 🛁 🛀 🧼 🪒 🧽 🧴 🛎 🔑 🗝 🚪 🪑 🛋 🛏 🛌 🧸 🖼 🛍
            🛒 🎁 🎈 🎏 🎀 🎊 🎉 🎎 🏮 🎐 🧧 ✉ 📩 📨 📧 💌 📥 📤 📦 🏷 📪 📫 📬 📭 📮 📯 📜 📃 📄 📑
            🧾 📊 📈 📉 🗒 🗓 📆 📅 🗑 📇 🗃 🗳 🗄 📋 📁 📂 🗂 🗞 📰 📓 📔 📒 📕 📗 📘 📙 📚 📖 🔖 🧷
            🔗 📎 🖇 📐 📏 🧮 📌 📍 ✂ 🖊 🖋 ✒ 🖌 🖍 📝 ✏ 🔍 🔎 🔏 🔐 🔒 🔓
        """)),
        Category("Symbols", "❤️", split("""
            ❤ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣ 💕 💞 💓 💗 💖 💘 💝 💟 ☮ ✝ ☪ 🕉 ☸ ✡ 🔯 🕎 ☯ ☦ 🛐
            ⛎ ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ 🆔 ⚛ 🉑 ☢ ☣ 📴 📳 🈶 🈚 🈸 🈺 🈷 ✴ 🆚 💮 🉐 ㊙
            ㊗ 🈴 🈵 🈹 🈲 🅰 🅱 🆎 🆑 🅾 🆘 ❌ ⭕ 🛑 ⛔ 📛 🚫 💯 💢 ♨ 🚷 🚯 🚳 🚱 🔞 📵 🚭 ❗ ❕ ❓
            ❔ ‼ ⁉ 🔅 🔆 〽 ⚠ 🚸 🔱 ⚜ 🔰 ♻ ✅ 🈯 💹 ❇ ✳ ❎ 🌐 💠 Ⓜ 🌀 💤 🏧 🚾 ♿ 🅿 🈳 🈂 🛂
            🛃 🛄 🛅 🚹 🚺 🚼 🚻 🚮 🎦 📶 🈁 🔣 ℹ 🔤 🔡 🔠 🆖 🆗 🆙 🆒 🆕 🆓 🔟 🔢 ▶ ⏸ ⏯ ⏹ ⏺ ⏭
            ⏮ ⏩ ⏪ ⏫ ⏬ ◀ 🔼 🔽 ➡ ⬅ ⬆ ⬇ ↗ ↘ ↙ ↖ ↕ ↔ ↪ ↩ ⤴ ⤵ 🔀 🔁 🔂 🔄 🔃 🎵 🎶 ➕
            ➖ ➗ ✖ ♾ 💲 💱 ™ © ® 〰 ➰ ➿ 🔚 🔙 🔛 🔝 🔜 ✔ ☑ 🔘 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🔺
            🔻 🔸 🔹 🔶 🔷 🔳 🔲 ▪ ▫ ◾ ◽ ◼ ◻ 🟥 🟧 🟨 🟩 🟦 🟪 ⬛ ⬜ 🟫 🔈 🔇 🔉 🔊 🔔 🔕 📣 📢
            💬 💭 🗯 ♠ ♣ ♥ ♦ 🃏 🎴 🀄 🕐 🕑 🕒 🕓 🕔 🕕 🕖 🕗 🕘 🕙 🕚 🕛
        """)),
    )

    const val MAX_RECENT = 32

    /** The recent list after using [e]: it moves to the front. */
    fun used(recent: List<String>, e: String): List<String> = (listOf(e) + recent.filter { it != e }).take(MAX_RECENT)

    private val cache = LruCache<String, Bitmap>(400)
    private val paint = Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER }

    /**
     * The emoji drawn small then blown up without smoothing: chunky pixels that sit with the rest
     * of the keyboard. [px] is the size of the little drawing; 18 reads well and still looks 8-bit.
     */
    fun pixel(e: String, px: Int = 18): Bitmap = cache.get("$px|$e") ?: run {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        paint.textSize = px * 0.86f
        val fm = paint.fontMetrics
        Canvas(bmp).drawText(e, px / 2f, px / 2f - (fm.ascent + fm.descent) / 2f, paint)
        cache.put("$px|$e", bmp)
        bmp
    }
}

// ======================================================================= clipboard

/**
 * What you've copied lately, for the clipboard strip. Kept in memory only: it's gone when the
 * keyboard stops or the phone restarts, and it's never saved or backed up.
 */
object Clips {
    class Clip(val text: String, val at: Long, val sensitive: Boolean) {
        var used = false
    }

    const val MAX = 20
    /** How long a fresh copy is offered on the strip. */
    const val FRESH_MS = 3 * 60_000L

    private val list = ArrayList<Clip>()
    var onChange: (() -> Unit)? = null

    fun all(): List<Clip> = synchronized(list) { list.toList() }

    fun add(text: String?, sensitive: Boolean = false, now: Long = SystemClock.elapsedRealtime()) {
        val t = text?.toString()?.takeIf { it.isNotBlank() }?.take(20_000) ?: return
        synchronized(list) {
            // The same text again just moves up; a clip seen before keeps its "used" mark.
            val old = list.firstOrNull { it.text == t }
            if (old != null && list.first() === old) return
            list.removeAll { it.text == t }
            list.add(0, Clip(t, old?.at ?: now, sensitive || old?.sensitive == true).also { it.used = old?.used == true })
            while (list.size > MAX) list.removeAt(list.size - 1)
        }
        onChange?.invoke()
    }

    /** Read what's on Android's clipboard now. Android only lets the keyboard in use see it. */
    fun read(context: Context) {
        if (!Prefs(context).kbClipboard) return
        try {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java) ?: return
            val clip: ClipData = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            val sensitive = clip.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
            add(clip.getItemAt(0).coerceToText(context)?.toString(), sensitive)
        } catch (e: Exception) {
            // Clipboard not readable right now: the strip just stays as it was.
        }
    }

    /** The newest copy, if it's recent and hasn't been pasted yet. */
    fun fresh(now: Long = SystemClock.elapsedRealtime()): Clip? = synchronized(list) {
        list.firstOrNull()?.takeIf { !it.used && now - it.at < FRESH_MS }
    }

    fun clear() {
        synchronized(list) { list.clear() }
        onChange?.invoke()
    }

    /** One line to show for a clip: secrets stay hidden, long text is trimmed. */
    fun preview(c: Clip, max: Int = 60): String {
        if (c.sensitive) return "•".repeat(8)
        val one = c.text.replace(Regex("\\s+"), " ").trim()
        return if (one.length > max) one.take(max - 1) + "…" else one
    }
}
