package app.tapgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Builds thousands of made-up screens and checks that copying gives what a person would expect. */
class SmartTest {
    private val rnd = Random(7)
    private val W = 10
    private val H = 20

    /** Lays text out like a phone does, wrapping at [width] pixels. "\n" is a real line break. */
    private fun block(text: String, x: Int, y: Int, width: Int = 100_000): OcrBlock {
        val lines = mutableListOf<OcrLine>()
        for (para in text.split("\n")) {
            var cur = mutableListOf<Pair<String, Box>>()
            var l = x
            fun top() = y + lines.size * 28
            for (w in para.split(" ")) {
                if (cur.isNotEmpty() && l + w.length * W > x + width) { lines += OcrLine(cur); cur = mutableListOf(); l = x }
                cur += w to Box(l, top(), l + w.length * W, top() + H)
                l += (w.length + 1) * W
            }
            lines += OcrLine(cur)
        }
        return OcrBlock(lines)
    }
    private fun items(vararg b: OcrBlock) = TextModel.words(b.toList(), emptyList())
    private fun smart(i: List<Item>) = Smart.text(i, Smart.Format.SMART) { true }
    private fun find(s: String) = Smart.find(items(block(s, 0, 0)))
    private fun value(s: String, k: Kind) = find(s).filter { it.kind == k }.map { it.value }

    private val before = listOf("", "Call ", "Contact us at ", "Hi Asha, please see ", "Details: ", "(", "Pay to ", "नमस्ते ", "Send it to ")
    private val after = listOf("", ".", ",", " today", " or reply here.", ")", "!", " for help", " और बताएं", "?")

    private val samples: Map<Kind, List<Pair<String, String>>> = mapOf(
        Kind.PHONE to listOf("9876543210" to "9876543210", "98765 43210" to "9876543210", "+91 98765 43210" to "+919876543210", "+91-9876543210" to "+919876543210",
            "+919876543210" to "+919876543210", "09876543210" to "09876543210", "987-654-3210" to "9876543210", "(415) 555-2671" to "4155552671", "+1 415-555-2671" to "+14155552671",
            "+44 20 7946 0958" to "+442079460958", "1800 123 4567" to "18001234567", "1800-22-1111" to "1800221111", "022-24567890" to "02224567890", "+971 50 123 4567" to "+971501234567"),
        Kind.EMAIL to listOf("a.b@mail.co.in", "team+x@site.io", "SALES@Example.COM", "r_k99@gmail.com").map { it to it },
        Kind.URL to listOf("https://a.in/x?y=1&z=2", "www.example.com", "thequestunlocked.com", "github.com/a/b-c", "http://x.co/p_(1)", "bit.ly/3xYz9", "docs.site.dev/a#top").map { it to it },
        Kind.UPI to listOf("asha@okaxis", "9876543210@ybl", "shop.name@paytm", "r-k@oksbi").map { it to it },
        Kind.AMOUNT to listOf("₹1,299", "₹ 499.50", "Rs. 2,000", "Rs 75", "INR 10,000", "$19.99", "€5", "₹2.5 lakh", "1,200 INR").map { it to it },
        Kind.TAXID to listOf("ABCDE1234F", "HDFC0001234", "27ABCDE1234F1Z5").map { it to it },
    )

    @Test fun recognisesEveryKindInEverySetting() {
        var n = 0
        val wrong = mutableListOf<String>()
        for ((k, list) in samples) for ((raw, want) in list) for (b in before) for (a in after) for (extra in listOf("", "\nRegards", "\nSee 12 more items")) {
            n++
            val s = b + raw + a + extra
            if (value(s, k) != listOf(want)) wrong += "$k [$s] -> ${find(s)}"
        }
        assertTrue("${wrong.size} of $n wrong\n" + wrong.take(25).joinToString("\n"), wrong.isEmpty())
        println("kinds: $n screens")
    }

    @Test fun twoThingsSideBySideStaySeparate() {
        var n = 0
        val wrong = mutableListOf<String>()
        val all = samples.flatMap { (k, l) -> l.map { Triple(k, it.first, it.second) } }
        for (x in all) for (y in all) for (sep in listOf(" ", ", ", " or ", "\n", " / ", " | ")) {
            if (x.third == y.third) continue
            // "1,200 INR 98765 43210" is ambiguous even to a person.
            if (sep == " " && x.second.endsWith("INR") && y.second.first().let { it.isDigit() || it in "+(" }) continue
            n++
            val s = x.second + sep + y.second
            val got = find(s).map { it.kind to it.value }.toSet()
            if (got != setOf(x.first to x.third, y.first to y.third)) wrong += "[$s] -> $got"
        }
        assertTrue("${wrong.size} of $n wrong\n" + wrong.take(25).joinToString("\n"), wrong.isEmpty())
        println("pairs: $n screens")
    }

    @Test fun oneTimeCodes() {
        var n = 0
        val wrong = mutableListOf<String>()
        val forms = listOf("%s is your OTP for login", "Your OTP is %s. Do not share it.", "Your verification code: %s", "Use %s as your one-time password. Valid for 10 minutes.",
            "OTP for txn of ₹4,999.00 at Shop is %s", "Dear customer, OTP: %s valid till 14:30 on 25/12/2026", "Enter the code\n%s\nto verify your account", "G-%s is your Google verification code",
            "%s is the OTP for card ending 4417 for INR 1200.00", "Your login code is %s", "<#> %s is your security code. Ref 88")
        for (f in forms) for (len in 4..8) repeat(40) {
            n++
            val otp = (1..len).map { rnd.nextInt(1, 10) }.joinToString("")
            if ("G-" in f && len != 6) return@repeat
            val shown = if (len == 6 && it % 3 == 0 && "G-" !in f) otp.take(3) + (if (it % 2 == 0) " " else "-") + otp.drop(3) else otp
            val got = value(f.format(shown), Kind.OTP)
            if (got != listOf(otp)) wrong += "[${f.format(shown)}] -> $got"
        }
        assertTrue("${wrong.size} of $n wrong\n" + wrong.take(25).joinToString("\n"), wrong.isEmpty())
        // Big digits on their own under a heading.
        val i = items(block("Verification code", 0, 0), block("482 913", 0, 100))
        assertEquals("482913", Smart.suggestions(i, Smart.find(i)).first().value)
        println("codes: $n screens")
    }

    @Test fun ordinaryTextIsLeftAlone() {
        for (s in listOf("Meet at 10:30 with 1200 people", "Version 1.2.3.4 released", "Score 120-118 final", "In 2026 we sold 45000 units", "Hello world. How are you?", "e.g. this i.e. that",
            "Call me maybe", "I ordered pizza and used coupons", "Pin the tail on it", "Chapter 12, page 300", "node.js and vue.js", "He said ok.Then left", "Open the case carefully", "use hello world", "Room service available"))
            assertEquals("[$s]", emptyList<Entity>(), find(s))
        assertEquals(emptyList<String>(), value("Card 4111 1111 1111 1111 expires", Kind.PHONE))
        assertEquals(emptyList<String>(), value("Pay before 2026-12-25 1500 units", Kind.PHONE))
        assertEquals(emptyList<String>(), value("example.com/a-very-long…", Kind.URL))
    }

    @Test fun labelledCodesAndAddresses() {
        for ((s, v) in listOf("Order ID: 408-1234567-1234567" to "408-1234567-1234567", "Use code SAVE20 at checkout" to "SAVE20", "PNR 4512345678" to "4512345678", "Order ID 9876543210" to "9876543210",
            "Tracking number: EK123456789IN" to "EK123456789IN", "Coupon code: FESTIVE" to "FESTIVE", "UTR No. 123456789012" to "123456789012", "Invoice #INV-2091 paid" to "INV-2091", "A/c no: 5010 1234 5678 90".take(24) to "5010 1234 5678"))
            assertEquals(s, listOf(v), value(s, Kind.CODE))
        assertEquals("12, MG Road, Andheri West, Mumbai 400058", value("12, MG Road, Andheri West,\nMumbai 400058", Kind.ADDRESS).single())
    }

    private val vocab = "the of a and screen copying phone people water in on with every important something light under information about small at river is morning understanding we it".split(" ")
    private fun sentence(n: Int) = (1..n).joinToString(" ") { vocab.random(rnd) }.replaceFirstChar { it.uppercase() } + "."

    @Test fun wrappedParagraphsComeBackWhole() {
        var n = 0
        var bad = 0
        var example = ""
        repeat(6000) {
            val paras = List(rnd.nextInt(1, 4)) { sentence(rnd.nextInt(12, 60)) }
            val width = rnd.nextInt(320, 1000)
            var y = 0
            val blocks = paras.map { p -> block(p, 40, y, width).also { b -> y = b.box.b + 60 } }
            val got = smart(items(*blocks.toTypedArray()))
            val want = paras.reduce { a, b -> "$a\n\n$b" }
            n++
            if (got.replace("\n\n", "\n") != want.replace("\n\n", "\n")) { bad++; if (example.isEmpty()) example = "width $width\nWANT $want\nGOT  $got" }
        }
        println("paragraphs: $n screens, $bad wrong")
        assertTrue("$bad of $n\n$example", bad == 0)
    }

    @Test fun listsKeepTheirLines() {
        var n = 0
        for (mark in listOf("• ", "- ", "1. ", "a) ", "✓ ")) repeat(300) {
            val lines = List(rnd.nextInt(2, 8)) { mark + sentence(rnd.nextInt(3, 9)) }
            assertEquals(lines.joinToString("\n"), smart(items(block(lines.joinToString("\n"), 0, 0))))
            n++
        }
        for (menu in listOf("Settings\nAccounts\nPrivacy", "Home\nSearch\nLibrary\nProfile", "Wi-Fi\nBluetooth\nMobile data")) assertEquals(menu, smart(items(block(menu, 0, 0))))
        println("lists: $n screens")
    }

    @Test fun tablesKeepRowsAndColumns() {
        var n = 0
        repeat(2000) {
            val cols = rnd.nextInt(2, 5)
            val rows = rnd.nextInt(2, 9)
            val cell = List(rows) { List(cols) { c -> if (c == 0) List(rnd.nextInt(1, 4)) { vocab.random(rnd) }.joinToString(" ") else "₹${rnd.nextInt(1, 9999)}" } }
            // Text recognition may group a table by column, by row, or one block per cell.
            val blocks = when (it % 3) {
                0 -> List(cols) { c -> block(List(rows) { r -> cell[r][c] }.joinToString("\n"), c * 450, 0) }
                1 -> List(rows) { r -> OcrBlock(listOf(OcrLine(List(cols) { c -> block(cell[r][c], c * 450, r * 28).lines[0].words }.flatten()))) }
                else -> List(rows) { r -> List(cols) { c -> block(cell[r][c], c * 450, r * 28) } }.flatten()
            }.shuffled(rnd)
            assertEquals(cell.joinToString("\n") { it.joinToString("\t") }, smart(items(*blocks.toTypedArray())))
            n++
        }
        println("tables: $n screens")
    }

    @Test fun columnsOfProseReadOneAfterTheOther() {
        repeat(300) {
            val a = sentence(40)
            val b = sentence(40)
            assertEquals("$a\n\n$b", smart(items(block(a, 0, 0, 600), block(b, 700, 0, 600))))
        }
    }

    @Test fun scrollingAndAddingDropsTheOverlap() {
        repeat(3000) {
            val words = List(200) { vocab.random(rnd) + rnd.nextInt(50) }
            val cut = rnd.nextInt(60, 140)
            val over = rnd.nextInt(4, 50)
            assertEquals(words.joinToString(" "), Smart.stitch(words.take(cut).joinToString(" "), words.drop(cut - over).joinToString(" ")))
        }
        assertEquals("one two\nthree four", Smart.stitch("one two", "three four"))
        assertEquals("a b c d e", Smart.stitch("a b c d e", "b c d e"))
    }

    @Test fun selectionRulesHoldForAnySelection() {
        repeat(5000) {
            val i = items(block(sentence(20), 0, 0, 400), block(samples.values.flatten().random(rnd).first, 0, 400), block("Total ₹500", 0, 500))
            val on = BooleanArray(i.size) { rnd.nextInt(3) == 0 }
            val picked = i.indices.filter { on[it] }.map { i[it].text }
            for (f in Smart.Format.values()) {
                val out = Smart.text(i, f) { on[it] }
                // Nothing lost, nothing invented, order kept. (A lone word may lose a trailing comma.)
                if (picked.size > 1) assertEquals(picked, out.split(Regex("\\s+")))
            }
            Smart.find(i).forEach { assertTrue(it.items.first >= 0 && it.items.last < i.size) }
        }
    }

    @Test fun systemBarsAndCutOffText() {
        val ui = listOf(UiText("A very long title that the app has cut short", Box(0, 100, 300, 130), false))
        val i = TextModel.words(listOf(block("10:42 5G", 0, 0), block("A very long title…", 0, 105)), ui, listOf(Box(0, 0, 1000, 60)))
        assertEquals("A very long title", Smart.text(i, Smart.Format.SMART) { !i[it].noise }.trimEnd('…'))
        assertEquals("A very long title that the app has cut short", i.last().full)
    }

    @Test fun selectingAKnownThingCopiesItClean() {
        val i = items(block("Call +91 98765 43210, thanks", 0, 0))
        val e = Smart.only(i, Smart.find(i)) { it in 1..3 }
        assertEquals("+919876543210", e?.value)
        assertEquals("Hello", Smart.text(items(block("Hello, there", 0, 0)), Smart.Format.SMART) { it == 0 })
    }
}
