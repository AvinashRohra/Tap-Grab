package app.tapgrab

import kotlin.math.max
import kotlin.math.min

enum class Kind(val label: String) {
    OTP("Code"), CODE("ID"), PHONE("Phone"), EMAIL("Email"), UPI("UPI"), URL("Link"),
    TAXID("ID"), AMOUNT("Amount"), DATE("Date"), TAG("Tag"), ADDRESS("Address"), FULL("Full text")
}

/** Something recognised on screen. [value] is what gets copied; [items] are the words it covers. */
data class Entity(val kind: Kind, val value: String, val items: IntRange)

/** Works out what the text on screen is, so copying it takes one tap. Pure Kotlin. */
object Smart {
    private val TLD = "com|in|org|net|io|co|ai|app|dev|gov|edu|info|me|tv|xyz|uk|us|ca|au|de|fr|eu|biz|shop|store|online|site|tech|gg|ly|be|page|link|club|live|news|blog|cloud"
    private val UPI_HANDLES = "okaxis|oksbi|okhdfcbank|okicici|ybl|ibl|axl|paytm|ptsbi|pthdfc|ptaxis|ptyes|upi|apl|yapl|rapl|axisb|icici|sbi|hdfcbank|kotak|axisbank|yesbank|indus|federal|barodampay|cnrb|pnb|idfcbank|superyes|slc|jupiteraxis|fam|naviaxis|waicici|waaxis|wahdfcbank|wasbi|freecharge|mbk|airtel|jio|postbank"
    private val I = RegexOption.IGNORE_CASE

    private class Rule(val kind: Kind, val re: Regex, val clean: (String) -> String = { it })

    private val email = Rule(Kind.EMAIL, Regex("""(?<![\w.+-])[A-Za-z0-9][A-Za-z0-9._%+-]*@(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}(?![\w@])"""))
    private val url = Rule(Kind.URL, Regex("""(?<![\w@./-])(?:https?://[^\s<>"“”]+|www\.[^\s<>"“”]+|(?:[a-z0-9][a-z0-9-]*\.)+(?:$TLD)(?![\w.-]*[\w@])(?:[/?#][^\s<>"“”]*)?|(?:[a-z0-9][a-z0-9-]*\.)+(?:$TLD)[/?#][^\s<>"“”]*)""", I), ::trimUrl)
    private val upi = Rule(Kind.UPI, Regex("""(?<![\w.@-])[\w.-]{2,}@(?:$UPI_HANDLES)(?![\w@]|\.\w)""", I))
    private const val NUM = """\d{1,9}(?!\d)(?:,\d{2,3})*(?:\.\d+)?"""
    private val amount = Rule(Kind.AMOUNT, Regex("""(?<!\w)(?:₹|Rs\.?|INR|US\$|\$|€|£|USD|EUR|GBP|AED)[ ]?$NUM(?:[ ]?(?:lakhs?|crores?|cr|million|billion|bn|k|L|M)\b)?(?:/-)?|(?<![\w.,])$NUM[ ]?(?:₹|€|£|INR|USD|EUR|rupees)(?!\w|[ ]?\d)"""))
    private val taxId = Rule(Kind.TAXID, Regex("""(?<![\w-])(?:\d{2}[A-Z]{5}\d{4}[A-Z][A-Z\d]Z[A-Z\d]|[A-Z]{5}\d{4}[A-Z]|[A-Z]{4}0[A-Z\d]{6})(?![\w-])"""))
    private const val MON = "(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*"
    private val date = Rule(Kind.DATE, Regex("""(?<![\w/.-])(?:\d{4}-\d{1,2}-\d{1,2}|\d{1,2}[/.-]\d{1,2}[/.-](?:\d{4}|\d{2})|\d{1,2}(?:st|nd|rd|th)?[ -]$MON,?(?:[ -]'?\d{2,4})?|$MON[ ]\d{1,2}(?:st|nd|rd|th)?(?:,?[ ]\d{4})?)(?![\w/-])""", I))
    private val tag = Rule(Kind.TAG, Regex("""(?<![\w@#/])[@#][\p{L}_][\p{L}\p{M}\d_.]*[\p{L}\p{M}\d_]"""))

    // Phone numbers: split a stretch of digits into pieces that each look like a full number.
    private val digitRun = Regex("""(?<![\w+@/.-])(?:\(\d{2,4}\)|\+?\d)[\d ().-]*\d(?![\w@])""")
    private val phoneShapes = listOf(
        """(?:\+?91[ -]?|0)?[6-9]\d{4}[ -]?\d{5}""",
        """(?:\+?91[ -]?|0)?[6-9]\d{2}[ -]\d{3}[ -]\d{4}""",
        """(?:\+?1[ .-]?)?(?:\([2-9]\d{2}\)[ ]?|[2-9]\d{2}[ .-])\d{3}[ .-]\d{4}""",
        """1[89]00[ -]?\d{2,3}[ -]?\d{3,4}""",
        """0\d{2,4}[ -]\d{6,8}""",
        """\+\d{1,3}(?:[ .-]?\(?\d{1,5}\)?){2,5}"""
    ).map(::Regex)
    private fun isPhone(s: String) = s.count { it.isDigit() } in 8..15 && phoneShapes.any { it.matches(s) }

    private fun phonesIn(t: String): List<IntRange> = digitRun.findAll(t).flatMap { m ->
        val tok = Regex("[^ ]+").findAll(m.value).map { it.range }.toList()
        fun part(a: Int, b: Int) = m.value.substring(tok[a].first, tok[b].last + 1)
        fun digits(i: Int) = part(i, i).count { it.isDigit() }
        fun tile(a: Int): List<IntRange>? {
            if (a == tok.size) return emptyList()
            for (b in min(tok.size, a + 6) - 1 downTo a) if (isPhone(part(a, b))) tile(b + 1)?.let { return listOf(a..b) + it }
            return null
        }
        val found = tile(0) ?: buildList {
            // Something else is mixed in, like a list number. Accept only pieces that clearly stand alone.
            var a = 0
            while (a < tok.size) {
                val b = (min(tok.size, a + 6) - 1 downTo a).firstOrNull { b ->
                    isPhone(part(a, b)) && ((a == b && digits(a) >= 10) || ((a == 0 || digits(a - 1) <= 2) && (b == tok.size - 1 || digits(b + 1) <= 2)))
                }
                if (b != null) { add(a..b); a = b + 1 } else a++
            }
        }
        found.map { m.range.first + tok[it.first].first..m.range.first + tok[it.last].last }
    }.toList()

    // "Order ID: ABC-123", "use code SAVE20", "PNR 4512345678"
    private val labelled = Regex(
        """(?<!\w)(?:order|tracking|track|awb|ref(?:erence)?|booking|pnr|coupon|promo|voucher|discount|txn|transaction|utr|rrn|invoice|bill|ticket|case|application|consignment|shipment|serial|imei|model|a/?c|account|customer|use|apply|room|meeting|invite|referral)""" +
            """(?:[ ](?:id|no|number|num|code|key|serial))*\b\.?[ ]?[#:=–-]{0,2}[ \n]?#?([A-Za-z0-9][A-Za-z0-9/_-]{3,}(?:[ ]\d{4}){0,4})(?!\w)""", I)
    private val otpWord = Regex("""(?<!\w)(?:otp|o\.t\.p|one[- ]time|pass ?code|verification|verify|security code|login code|sign[- ]?in code|auth(?:entication)? code|2fa|(?:is|enter)[ ](?:your|the)[ ](?:[\w]+[ ]){0,2}(?:code|pin))(?!\w)|(?<!\w)code(?=[ ]?(?:is|:))|ओटीपी""", I)
    private val otpValue = Regex("""(?<![\w.,/₹$€£+-])(?<!\d[ :])(?<!₹[ ])(?<!Rs[. ])(?<!Rs\.[ ])(?<!INR[ ])(?:[A-Z]-)?(\d{3}[ -]\d{3}|\d{4,8})(?![\w/₹%:-])(?![.,]\d)(?![ ]?(?:min|sec|hour|day|rupee))""", I)
    private val pin = Regex("""(?<!\d)[1-9]\d{2}[ ]?\d{3}(?!\d)|\b[A-Z]{2}[ ]\d{5}(?:-\d{4})?\b""")

    private fun phone(s: String) = (if (s.trimStart().startsWith("+")) "+" else "") + s.filter { it.isDigit() }

    private fun trimUrl(s: String): String {
        var u = s
        while (u.isNotEmpty()) {
            val c = u.last()
            val open = when (c) { ')' -> '('; ']' -> '['; '}' -> '{'; else -> null }
            if (c in ".,;:!?'’*_|" || (open != null && u.count { it == c } > u.count { it == open })) u = u.dropLast(1) else break
        }
        return u
    }

    /** Text of consecutive items, remembering which item each character came from. */
    private class Run(val text: String, val from: List<Int>, val first: Int) {
        fun items(r: IntRange): IntRange = itemAt(r.first)..itemAt(r.last)
        private fun itemAt(ch: Int): Int = first + from.indexOfLast { it <= ch }
    }

    private fun runs(items: List<Item>): List<Run> {
        val out = mutableListOf<Run>()
        var i = 0
        while (i < items.size) {
            val start = i
            val sb = StringBuilder()
            val from = mutableListOf<Int>()
            while (i < items.size && items[i].block == items[start].block) {
                if (i > start) sb.append(if (items[i].line == items[i - 1].line) ' ' else '\n')
                from += sb.length
                sb.append(items[i].text)
                i++
            }
            out += Run(sb.toString(), from, start)
        }
        return out
    }

    fun find(items: List<Item>): List<Entity> {
        val out = mutableListOf<Entity>()
        val runs = runs(items)
        runs.forEachIndexed { ri, run ->
            val t = run.text
            val used = BooleanArray(t.length)
            fun take(kind: Kind, value: String, r: IntRange): Boolean {
                if (r.isEmpty() || r.any { used[it] } || value.isBlank()) return false
                if (kind == Kind.URL && (value.endsWith("…") || "..." in value)) return false // cut off on screen
                r.forEach { used[it] = true }
                out += Entity(kind, value, run.items(r))
                return true
            }
            fun apply(rule: Rule) = rule.re.findAll(t).forEach { m ->
                val v = rule.clean(m.value)
                val len = if (rule.kind == Kind.URL) v.length else m.value.length
                take(rule.kind, v, m.range.first until m.range.first + len)
            }
            apply(email); apply(url); apply(upi); apply(amount); apply(taxId); apply(date)

            // One-time codes need a word nearby that says so: here, or in the block just before or after.
            val here = otpWord.containsMatchIn(t)
            val near = here || (t.length <= 12 && listOf(ri - 1, ri + 1).any { k -> runs.getOrNull(k)?.let { otpWord.containsMatchIn(it.text) } == true })
            if (near) {
                val word = otpWord.find(t)?.range?.first ?: 0
                otpValue.findAll(t).filter { m -> m.groups[1]!!.range.none { used[it] } }
                    .minByOrNull { kotlin.math.abs(it.range.first - word) }
                    ?.let { m -> take(Kind.OTP, m.groupValues[1].filter { it.isDigit() }, m.range) }
            }
            labelled.findAll(t).forEach { m ->
                val g = m.groups[1]!!
                val v = g.value.trimEnd('-', '/', '_')
                val digits = v.count { it.isDigit() }
                if (digits >= 3 || (digits >= 1 && v.length >= 5) || (v.length >= 5 && v == v.uppercase() && m.value.contains("code", true)))
                    take(Kind.CODE, v, g.range.first until g.range.first + v.length)
            }
            val free = String(CharArray(t.length) { if (used[it]) '\u0001' else t[it] })
            phonesIn(free).forEach { take(Kind.PHONE, phone(t.substring(it)), it) }
            apply(tag)
            val flat = t.replace('\n', ' ')
            if (!here && flat.count { it == ',' } >= 2 && flat.length in 20..260 && flat.count { it.isLetter() } > 12 &&
                pin.findAll(t).any { m -> m.range.none { used[it] } && m.range.last > t.length / 2 })
                out += Entity(Kind.ADDRESS, flat, run.first..run.first + run.from.size - 1)
        }
        return out
    }

    /** The few things most worth offering, best first. */
    fun suggestions(items: List<Item>, found: List<Entity>): List<Entity> = found
        .filter { e -> e.kind != Kind.DATE && e.kind != Kind.TAG && e.items.none { items[it].noise } }
        .distinctBy { it.kind to it.value.lowercase() }
        .sortedBy { it.kind.ordinal }
        .let { l -> l.filter { it.kind != Kind.AMOUNT } + l.filter { it.kind == Kind.AMOUNT }.take(if (l.size > 4) 1 else 3) }
        .take(8)

    /** What the whole selection is, if it is exactly one recognised thing. */
    fun only(items: List<Item>, found: List<Entity>, on: (Int) -> Boolean): Entity? {
        val sel = items.indices.filter(on)
        if (sel.isEmpty()) return null
        return found.filter { e -> sel.first() == e.items.first && sel.last() == e.items.last && sel.size == e.items.count() }
            .minByOrNull { it.kind.ordinal }
    }

    // --- Turning a selection into clean text ---

    enum class Format(val label: String) { SMART("Smart"), LINES("Line by line"), ONE_LINE("One line") }

    private val bullet = Regex("""^(?:[•◦▪▫●○■□‣⁃✓✔✗★☆→·*–—-]|\(?\d{1,3}[.)]|\(?[a-zA-Z][.)])$""")
    private val bulletStart = Regex("""^[•◦▪●○■‣✓✔→].*""")

    private class Line(val items: List<Item>, val block: Int, cellOf: Map<Item, Int>) {
        val box = items.map { it.box }.reduce(Box::plus)
        val words get() = items.size
        val cells: List<List<Item>> by lazy { items.groupBy { cellOf[it] }.values.toList() }
    }

    /** Numbers the pieces of each line that are separated by a gap much wider than a space. */
    private fun cellNumbers(items: List<Item>): Map<Item, Int> {
        val out = java.util.IdentityHashMap<Item, Int>()
        items.forEachIndexed { i, it ->
            val p = items.getOrNull(i - 1)
            out[it] = when {
                p == null || p.line != it.line -> 0
                it.box.l - p.box.r > 2 * max(it.box.h, 8) -> out[p]!! + 1
                else -> out[p]!!
            }
        }
        return out
    }

    /** [exact]: keep every chosen character, for selections the person adjusted by hand. */
    fun text(items: List<Item>, format: Format, exact: Boolean = false, on: (Int) -> Boolean): String {
        val sel = items.filterIndexed { i, _ -> on(i) }
        if (sel.isEmpty()) return ""
        if (sel.size == 1) return if (exact) sel[0].text else tidy(sel[0].text)
        if (format == Format.ONE_LINE) return sel.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
        val cellOf = cellNumbers(items)
        val lines = sel.groupBy { it.line }.values.map { Line(it, it.first().block, cellOf) }
        if (format == Format.LINES) return lines.joinToString("\n") { l -> l.items.joinToString(" ") { it.text } }

        val rows = tableRows(lines)
        val inTable = rows.flatten().flatten().toSet()
        // Tables become one piece each; everything else stays in its block.
        class Piece(val box: Box, val text: String, val prose: Boolean, val single: Boolean)
        val right = items.groupBy { it.block }.mapValues { e -> e.value.maxOf { it.box.r } }
        val left = items.groupBy { it.block }.mapValues { e -> e.value.minOf { it.box.l } }
        val pieces = mutableListOf<Piece>()
        rows.forEach { table ->
            pieces += Piece(table.flatten().map { it.box }.reduce(Box::plus),
                table.joinToString("\n") { r -> r.flatMap { it.cells }.sortedBy { it.first().box.l }.joinToString("\t") { c -> c.joinToString(" ") { it.text } } }, true, false)
        }
        lines.filter { it !in inTable }.groupBy { it.block }.forEach { (b, ls) ->
            pieces += Piece(ls.map { it.box }.reduce(Box::plus), paragraph(ls, left[b]!!, right[b]!!), ls.size > 1 && ls.sumOf { it.words } >= 8, ls.size == 1)
        }
        val ordered = TextModel.readingOrder(pieces) { it.box }
        val sb = StringBuilder(ordered[0].text)
        for (i in 1 until ordered.size) {
            val a = ordered[i - 1]
            val b = ordered[i]
            val sameRow = a.box.cy in b.box.t..b.box.b && b.box.cy in a.box.t..a.box.b && a.single && b.single
            sb.append(if (sameRow) " " else if (a.prose && b.prose) "\n\n" else "\n").append(b.text)
        }
        return sb.toString()
    }

    /** One word on its own: drop punctuation that belongs to the sentence around it. */
    private fun tidy(s: String): String {
        if (s.any { it.isWhitespace() }) return s.trim()
        val t = s.trim().trimEnd(',', ';', ':').trim('"', '“', '”', '‘', '’')
        val u = if (t.startsWith("(") && ')' !in t.dropLast(1)) t.removePrefix("(").removeSuffix(")")
            else if (t.endsWith(")") && '(' !in t) t.removeSuffix(")") else t
        return u.ifEmpty { s }
    }

    /** Joins lines that only wrapped because the screen is narrow; keeps lists and headings apart. */
    private fun paragraph(ls: List<Line>, left: Int, right: Int): String {
        val sb = StringBuilder()
        val prose = ls.size > 1 && ls.sumOf { it.words } >= ls.size * 2.5
        ls.forEachIndexed { i, l ->
            val t = l.items.joinToString(" ") { it.text }
            if (i == 0) { sb.append(t); return@forEachIndexed }
            val p = ls[i - 1]
            val first = l.items.first()
            val list = (l.words > 1 && bullet.matches(first.text)) || bulletStart.matches(first.text)
            val ratio = p.box.h.toFloat() / max(1, l.box.h)
            // Would the next word have fitted on the line above? If so, the break was deliberate.
            val space = p.items.sumOf { it.box.w } / max(1, p.items.sumOf { it.text.length })
            val fits = p.box.r + space + first.box.w < right - space / 2
            // A nearly full line running on in lower case is also a wrap ("...the\nend.").
            val runsOn = p.items.last().text.last() !in ".!?:;।" && first.text.first().isLowerCase() && p.box.r - left > (right - left) * 0.7
            val wrapped = prose && !list && (!fits || runsOn) && ratio in 0.6f..1.65f
            val last = sb.lastOrNull()
            when {
                !wrapped -> sb.append('\n')
                last == '-' && sb.length > 1 && sb[sb.length - 2].isLetter() && first.text.first().isLowerCase() -> sb.setLength(sb.length - 1)
                cjk(last) && cjk(first.text.first()) -> Unit
                else -> sb.append(' ')
            }
            sb.append(t)
        }
        return sb.toString()
    }

    private fun cjk(c: Char?) = c != null && Character.UnicodeScript.of(c.code).let {
        it == Character.UnicodeScript.HAN || it == Character.UnicodeScript.HIRAGANA || it == Character.UnicodeScript.KATAKANA
    }

    /** Runs of two or more rows that each hold several short cells side by side. */
    private fun tableRows(lines: List<Line>): List<List<List<Line>>> {
        val rows = mutableListOf<MutableList<Line>>()
        for (l in lines.sortedBy { it.box.cy }) {
            val r = rows.lastOrNull()
            if (r != null && r.all { l.box.cy in it.box.t..it.box.b && it.box.cy in l.box.t..l.box.b }) r += l else rows += mutableListOf(l)
        }
        fun cells(r: List<Line>) = r.flatMap { it.cells }
        val tables = mutableListOf<MutableList<List<Line>>>()
        var open = false
        for (r in rows) {
            val c = cells(r)
            if (c.size >= 2 && c.all { it.size <= 5 }) {
                if (open) tables.last() += r else tables += mutableListOf<List<Line>>(r)
                open = true
            } else open = false
        }
        // Text set in columns has long lines on average; a table does not.
        return tables.filter { t -> t.size >= 2 && t.flatMap(::cells).map { it.size }.average() <= 3.5 }
    }

    /** Adds a new grab to the last one, dropping the part both screens show. */
    fun stitch(old: String, new: String): String {
        val a = Regex("\\S+").findAll(old).toList()
        val b = Regex("\\S+").findAll(new).toList()
        for (k in min(min(a.size, b.size), 600) downTo 4) {
            var bad = 0
            val limit = k / 12
            for (i in 0 until k) if (a[a.size - k + i].value != b[i].value && ++bad > limit) break
            if (bad <= limit) return old.trimEnd() + if (k == b.size) "" else new.substring(b[k - 1].range.last + 1)
        }
        return old.trimEnd() + "\n" + new.trimStart()
    }
}
