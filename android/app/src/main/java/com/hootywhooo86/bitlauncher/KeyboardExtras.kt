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
    /**
     * An emoji to offer on the strip for a word as you type it ("love" -> ❤️). Everyday words only,
     * one emoji each, so the strip doesn't turn into a slot machine.
     */
    private val FOR_WORD: Map<String, String> = mapOf("love" to "❤️", "heart" to "❤️", "lol" to "😂", "lmao" to "🤣", "haha" to "😂", "happy" to "😊", "smile" to "😊", "sad" to "😢", "cry" to "😭", "crying" to "😭", "angry" to "😠", "mad" to "😡", "laugh" to "😂", "funny" to "😂", "wink" to "😉", "kiss" to "😘", "kisses" to "😘", "hug" to "🤗", "hugs" to "🤗", "cool" to "😎", "wow" to "😮", "omg" to "😱", "scared" to "😱", "tired" to "😴", "sleep" to "😴", "sleepy" to "😴", "sick" to "🤒", "think" to "🤔", "thinking" to "🤔", "hmm" to "🤔", "shh" to "🤫", "party" to "🥳", "celebrate" to "🥳", "yay" to "🥳", "birthday" to "🎂", "cake" to "🎂", "gift" to "🎁", "present" to "🎁", "thanks" to "🙏", "thank" to "🙏", "please" to "🙏", "pray" to "🙏", "yes" to "👍", "ok" to "👌", "okay" to "👌", "good" to "👍", "nice" to "👍", "great" to "👍", "no" to "👎", "bad" to "👎", "clap" to "👏", "congrats" to "🎉", "congratulations" to "🎉", "wave" to "👋", "hi" to "👋", "hello" to "👋", "hey" to "👋", "bye" to "👋", "strong" to "💪", "muscle" to "💪", "gym" to "💪", "workout" to "💪", "fire" to "🔥", "hot" to "🔥", "lit" to "🔥", "cold" to "🥶", "freezing" to "🥶", "snow" to "❄️", "sun" to "☀️", "sunny" to "☀️", "rain" to "🌧️", "rainy" to "🌧️", "storm" to "⛈️", "star" to "⭐", "stars" to "✨", "sparkle" to "✨", "rainbow" to "🌈", "moon" to "🌙", "night" to "🌙", "flower" to "🌸", "flowers" to "💐", "rose" to "🌹", "tree" to "🌳", "dog" to "🐶", "puppy" to "🐶", "cat" to "🐱", "kitty" to "🐱", "bear" to "🐻", "bird" to "🐦", "fish" to "🐟", "horse" to "🐴", "pig" to "🐷", "cow" to "🐮", "monkey" to "🐵", "unicorn" to "🦄", "bee" to "🐝", "butterfly" to "🦋", "snake" to "🐍", "pizza" to "🍕", "burger" to "🍔", "fries" to "🍟", "taco" to "🌮", "sushi" to "🍣", "noodles" to "🍜", "ramen" to "🍜", "bread" to "🍞", "cheese" to "🧀", "egg" to "🥚", "bacon" to "🥓", "chicken" to "🍗", "steak" to "🥩", "salad" to "🥗", "apple" to "🍎", "banana" to "🍌", "grapes" to "🍇", "strawberry" to "🍓", "watermelon" to "🍉", "cookie" to "🍪", "donut" to "🍩", "chocolate" to "🍫", "candy" to "🍬", "icecream" to "🍦", "popcorn" to "🍿", "coffee" to "☕", "tea" to "🍵", "beer" to "🍺", "beers" to "🍻", "wine" to "🍷", "cheers" to "🥂", "drink" to "🍹", "drinks" to "🍹", "food" to "🍽️", "dinner" to "🍽️", "lunch" to "🥪", "breakfast" to "🍳", "car" to "🚗", "bus" to "🚌", "train" to "🚆", "plane" to "✈️", "flight" to "✈️", "travel" to "✈️", "bike" to "🚲", "boat" to "⛵", "rocket" to "🚀", "home" to "🏠", "house" to "🏠", "school" to "🏫", "work" to "💼", "money" to "💰", "cash" to "💵", "rich" to "🤑", "phone" to "📱", "call" to "📞", "computer" to "💻", "laptop" to "💻", "game" to "🎮", "games" to "🎮", "gaming" to "🎮", "music" to "🎵", "song" to "🎶", "guitar" to "🎸", "movie" to "🎬", "movies" to "🍿", "book" to "📚", "books" to "📚", "photo" to "📷", "camera" to "📷", "time" to "⏰", "clock" to "⏰", "soon" to "🔜", "idea" to "💡", "light" to "💡", "lock" to "🔒", "key" to "🔑", "ball" to "⚽", "soccer" to "⚽", "football" to "🏈", "basketball" to "🏀", "baseball" to "⚾", "hockey" to "🏒", "golf" to "⛳", "tennis" to "🎾", "win" to "🏆", "winner" to "🏆", "trophy" to "🏆", "medal" to "🥇", "100" to "💯", "perfect" to "💯", "check" to "✅", "done" to "✅", "wrong" to "❌", "warning" to "⚠️", "question" to "❓", "sorry" to "😔", "oops" to "😅", "awkward" to "😬", "eyes" to "👀", "look" to "👀", "skull" to "💀", "dead" to "💀", "ghost" to "👻", "alien" to "👽", "robot" to "🤖", "poop" to "💩", "clown" to "🤡", "devil" to "😈", "angel" to "😇", "crazy" to "🤪", "yum" to "😋", "yummy" to "😋", "delicious" to "😋", "gross" to "🤮", "nerd" to "🤓", "shrug" to "🤷", "facepalm" to "🤦", "baby" to "👶", "boy" to "👦", "girl" to "👧", "man" to "👨", "woman" to "👩", "family" to "👪", "king" to "👑", "queen" to "👑", "crown" to "👑", "ring" to "💍", "diamond" to "💎", "christmas" to "🎄", "halloween" to "🎃", "pumpkin" to "🎃", "santa" to "🎅", "beach" to "🏖️", "ocean" to "🌊", "mountain" to "⛰️", "earth" to "🌍", "world" to "🌍", "run" to "🏃", "running" to "🏃", "dance" to "💃", "dancing" to "💃", "swim" to "🏊", "bed" to "🛏️", "shower" to "🚿", "hospital" to "🏥", "doctor" to "👨‍⚕️", "pill" to "💊", "bomb" to "💣", "boom" to "💥", "gun" to "🔫", "knife" to "🔪", "ninja" to "🥷", "wizard" to "🧙", "zombie" to "🧟", "vampire" to "🧛", "smart" to "🧠", "brain" to "🧠", "muscles" to "💪", "heartbreak" to "💔", "broken" to "💔", "kissing" to "😘", "blush" to "😊", "cute" to "🥰", "adorable" to "🥰", "loved" to "🥰", "proud" to "🥲", "excited" to "🤩", "amazing" to "🤩", "awesome" to "🤩", "hungry" to "😋", "bored" to "🥱", "nervous" to "😬", "confused" to "😕", "shocked" to "😲", "surprised" to "😮", "relieved" to "😌", "chill" to "😎", "calm" to "😌", "peace" to "✌️", "luck" to "🍀", "lucky" to "🍀", "weed" to "🌿", "plant" to "🌱", "cactus" to "🌵", "leaf" to "🍃", "fall" to "🍂", "autumn" to "🍂", "spring" to "🌷", "summer" to "☀️", "winter" to "❄️", "snowman" to "☃️", "umbrella" to "☂️", "wind" to "💨", "fast" to "💨", "water" to "💧", "sweat" to "💦", "tears" to "😭", "smoke" to "💨")

    fun forWord(word: String): String? = FOR_WORD[word.lowercase().replace("\u2019", "'")]

    /** An emoji with its Unicode name and keywords, for search. */
    class Named(val e: String, val name: String, val keys: List<String>)

    @Volatile
    private var named: List<Named>? = null

    /** Every emoji's name and keywords (assets/keyboard/emoji_names.txt), read once. */
    fun names(context: Context): List<Named> = named ?: synchronized(this) {
        named ?: (try {
            context.assets.open("keyboard/emoji_names.txt").bufferedReader().useLines { parseNames(it) }
        } catch (e: Exception) {
            emptyList()
        }).also { named = it }
    }

    /** "emoji<TAB>name<TAB>keywords" lines. Lone symbols get the colour mark, as on the page. */
    fun parseNames(lines: Sequence<String>): List<Named> = lines.filter { it.isNotEmpty() && it[0] != '#' }.mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 2) null
        else Named(if (p[0].codePointCount(0, p[0].length) == 1) p[0] + "\uFE0F" else p[0], p[1], p.getOrNull(2)?.split(' ')?.filter { it.isNotEmpty() } ?: emptyList())
    }.toList()

    /**
     * Emoji for a search, best first: every word you type has to match the start of a word in the
     * emoji's name or keywords. Whole-word name matches beat keywords, which beat partial ones.
     */
    fun search(list: List<Named>, query: String, max: Int = 96): List<String> {
        val q = query.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (q.isEmpty()) return emptyList()
        val whole = q.joinToString(" ")
        val scored = ArrayList<Pair<Int, String>>()
        for ((i, n) in list.withIndex()) {
            val nameWords = n.name.split(' ')
            var total = 0
            var ok = true
            for (w in q) {
                total += when {
                    nameWords.any { it == w } -> 0
                    n.keys.any { it == w } -> 1
                    nameWords.any { it.startsWith(w) } -> 2
                    n.keys.any { it.startsWith(w) } -> 3
                    else -> { ok = false; 0 }
                }
                if (!ok) break
            }
            if (!ok) continue
            if (n.name == whole) total -= 2
            scored += (total * 10_000 + i) to n.e
        }
        // The everyday word's own emoji first: "lol" is 😂 before anything else.
        return (listOfNotNull(forWord(whole)) + scored.sortedBy { it.first }.map { it.second }).distinct().take(max)
    }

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
 * keyboard stops or the phone restarts, and it's never saved or backed up. The one exception is a
 * clip you pin yourself, which is kept on the phone (never in backups) until you unpin it.
 */
object Clips {
    class Clip(val text: String, val at: Long, val sensitive: Boolean) {
        var used = false
    }

    const val MAX = 20
    /** How long a fresh copy is offered on the strip. */
    const val FRESH_MS = 3 * 60_000L

    private val list = ArrayList<Clip>()
    /** Clips you pinned: always at the top, never pushed off or cleared, kept across restarts. */
    private val pins = ArrayList<Clip>()
    var onChange: (() -> Unit)? = null
    /** Pins changed: save them. */
    var onPinsChanged: ((List<String>) -> Unit)? = null

    fun all(): List<Clip> = synchronized(list) { pins + list }

    fun pinned(c: Clip) = synchronized(list) { pins.any { it === c } }

    /** Load the saved pins (when the keyboard starts). */
    fun setPins(texts: List<String>) {
        synchronized(list) {
            pins.clear()
            texts.distinct().forEach { pins += Clip(it, 0L, false) }
            list.removeAll { c -> pins.any { it.text == c.text } }
        }
        onChange?.invoke()
    }

    /** Pin or unpin [c]. Hidden copies (passwords and the like) can't be pinned. False if it wasn't allowed. */
    fun togglePin(c: Clip): Boolean {
        if (c.sensitive) return false
        val texts = synchronized(list) {
            if (pins.any { it === c }) {
                pins.remove(c)
                list.add(0, c)
                while (list.size > MAX) list.removeAt(list.size - 1)
            } else {
                list.remove(c)
                pins.add(0, c)
            }
            pins.map { it.text }
        }
        onPinsChanged?.invoke(texts)
        onChange?.invoke()
        return true
    }

    fun add(text: String?, sensitive: Boolean = false, now: Long = SystemClock.elapsedRealtime()) {
        val t = text?.toString()?.takeIf { it.isNotBlank() }?.take(20_000) ?: return
        synchronized(list) {
            // The same text again just moves up; a clip seen before keeps its "used" mark.
            if (pins.any { it.text == t }) return // already pinned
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

// ======================================================================= contacts

/**
 * Names from your contacts, so the keyboard treats them as words. Only when you switch it on
 * and Android has given permission. Read fresh each time; never saved or sent anywhere.
 */
object Contacts {
    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Every first, middle and last name, each once. */
    fun names(context: Context, max: Int = 5000): List<String> {
        if (!allowed(context)) return emptyList()
        val out = LinkedHashSet<String>()
        try {
            context.contentResolver.query(
                android.provider.ContactsContract.Contacts.CONTENT_URI,
                arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null,
            )?.use { c ->
                while (c.moveToNext() && out.size < max) out += words(c.getString(0) ?: continue)
            }
        } catch (e: Exception) {
            // Contacts not readable right now: no names, typing works as before.
        }
        return out.toList()
    }

    /** The name-like words in a contact's name: "Mary-Jo O'Neil (work)" -> Mary, Jo, O'Neil. */
    fun words(name: String): List<String> = name.split(Regex("[\\s\\-,./()]+"))
        .map { it.trim('\'') }
        .filter { w -> w.length >= 2 && w.all { it.isLetter() || it == '\'' } && w[0].isUpperCase() }
}

