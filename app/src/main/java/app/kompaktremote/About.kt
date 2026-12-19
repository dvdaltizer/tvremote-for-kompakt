package app.kompaktremote

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.mudita.mmd.components.text.TextMMD

/**
 * The documents About shows in full, shipped inside the app so they read with no connection. They are in English
 * only; their row in About ([label]) and their screen's title (in MainActivity's pages) are in the phone's language.
 */
enum class Document(@StringRes val label: Int, val asset: String) {
    Privacy(R.string.doc_privacy, "docs/privacy-policy.md"),
    Terms(R.string.doc_terms, "docs/terms-of-use.md"),
    Licences(R.string.doc_licences, "licenses/NOTICES.txt"),
}

/**
 * About: what it is, who made it and how to reach them, what it does with
 * your information in a line, that Apple didn't make it, then the privacy policy, the terms and the licences in full,
 * a tip, and the credits.
 */
@Composable
internal fun AboutPage(onDocument: (Document) -> Unit, onCoffee: () -> Unit) {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
    Scrolling {
        // The app's name, its maker and the address are the same in every language.
        item { Fact(stringResource(R.string.about_app), stringResource(R.string.app_name)) }
        item { Fact(stringResource(R.string.about_version), version) }
        item { Fact(stringResource(R.string.about_made_by), stringResource(R.string.made_by_value)) }
        item { Fact(stringResource(R.string.about_questions), stringResource(R.string.support_email)) }
        item { Fact(stringResource(R.string.about_privacy), stringResource(R.string.about_privacy_value)) }
        item { Fact(stringResource(R.string.about_unofficial), stringResource(R.string.about_unofficial_value)) }
        for (document in Document.entries) item(document.name) { Item(stringResource(document.label)) { onDocument(document) } }
        item("coffee") { Item(stringResource(R.string.coffee)) { onCoffee() } }
        // One block, so a page turn never splits the credits.
        item("credits") { Credits() }
    }
}

/** A fact to read, as Mudita's About: a small bold label over the value. */
@Composable
private fun Fact(label: String, value: String) {
    Column(Modifier.fillMaxWidth().heightIn(min = 74.dp).semantics(mergeDescendants = true) {}
        .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp)) {
        TextMMD(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        TextMMD(value, style = MaterialTheme.typography.titleMedium, fontSize = 19.sp, modifier = Modifier.padding(top = 2.dp))
    }
    Dotted(Modifier.padding(horizontal = 20.dp))
}

/** Who made it, and the verse it was made under: centred, quiet, black on white. */
@Composable
private fun Credits() {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        TextMMD(stringResource(R.string.credits_made_with_love), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        TextMMD(stringResource(R.string.credits_by), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        Box(Modifier.padding(vertical = 16.dp).width(48.dp).height(1.dp).background(Color.Black))
        TextMMD(stringResource(R.string.credits_verse), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        TextMMD(stringResource(R.string.credits_verse_reference), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        TextMMD("2026", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
    }
}

/**
 * One of [Document]s, a page at a time. It's running text, so it has no scroll bar and gets the full width; swipes and
 * a screen reader turn its pages.
 */
@Composable
internal fun DocumentPage(doc: Document) {
    val context = LocalContext.current
    val blocks = remember(doc) {
        Doc.parse(runCatching { context.assets.open(doc.asset).bufferedReader().use { it.readText() } }.getOrDefault(""))
    }
    // The documents are in English only. In any other language their first line says so.
    val english = LocalConfiguration.current.locales[0].language == "en"
    val onlyEnglish = stringResource(R.string.doc_in_english)
    PagedColumn(scrollBar = false) {
        if (!english) item("english") { DocBlock(Doc.Block.Note(onlyEnglish)) }
        for ((i, b) in blocks.withIndex()) item("b$i") { DocBlock(b) }
    }
}

@Composable
private fun DocBlock(b: Doc.Block) {
    val reading = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 25.sp, color = Color.Black)
    val text = buildAnnotatedString {
        for ((piece, bold) in Doc.spans(b.text)) if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(piece) } else append(piece)
    }
    when (b) {
        is Doc.Block.Heading -> TextMMD(b.text, style = reading, fontWeight = FontWeight.Bold, fontSize = 20.sp,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp))
        is Doc.Block.Note -> Text(text, style = reading.copy(fontStyle = FontStyle.Italic, fontSize = 17.sp, lineHeight = 22.sp),
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp))
        is Doc.Block.Bullet -> Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 6.dp)) {
            TextMMD("•", style = reading, modifier = Modifier.width(18.dp))
            Text(text, style = reading)
        }
        is Doc.Block.Para -> Text(text, style = reading,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp))
    }
}

/**
 * The documents that ship inside the app, cut into blocks to show a page at a time. Written for the two kinds of text
 * they come in: short Markdown (# titles, ## sections, - bullets, **bold**, *a note in italics*) and plain licence
 * text, whose hard-wrapped lines are joined back into paragraphs so they fill the Kompakt's narrow screen. As
 * CompactClock's and App Grid's.
 */
object Doc {
    sealed class Block {
        abstract val text: String
        data class Heading(override val text: String) : Block()
        data class Para(override val text: String) : Block()
        data class Bullet(override val text: String) : Block()
        /** A line in italics, such as who made it and when it took effect. */
        data class Note(override val text: String) : Block()
    }

    fun parse(source: String): List<Block> {
        val out = mutableListOf<Block>()
        val lines = mutableListOf<String>()
        var bullet = false
        fun flush() {
            if (lines.isEmpty()) return
            val text = lines.joinToString(" ") { it.trim() }.replace(Regex("\\s+"), " ").trim()
            lines.clear()
            if (text.isEmpty()) return
            out += when {
                bullet -> Block.Bullet(text)
                text.length > 2 && text.startsWith("*") && !text.startsWith("**") && text.endsWith("*") -> Block.Note(text.trim('*').trim())
                else -> Block.Para(text)
            }
            bullet = false
        }
        for (raw in source.lines()) {
            val t = raw.trim()
            when {
                t.isEmpty() -> flush()
                // The document's own title: the screen's header says it.
                t.startsWith("# ") -> flush()
                t.startsWith("## ") -> { flush(); out += Block.Heading(t.removePrefix("## ").trim()) }
                // Licence sections, "==== Apache License 2.0 ====".
                t.startsWith("====") && t.endsWith("====") -> { flush(); out += Block.Heading(t.trim('=').trim()) }
                t.startsWith("- ") -> { flush(); bullet = true; lines += t.removePrefix("- ") }
                else -> lines += t
            }
        }
        flush()
        return out
    }

    /** [text] in pieces, each bold or not, from Markdown's **bold**. */
    fun spans(text: String): List<Pair<String, Boolean>> {
        val parts = text.split("**")
        // An odd count of ** leaves the last one as written.
        if (parts.size % 2 == 0) return listOf(text to false)
        return parts.mapIndexedNotNull { i, s -> if (s.isEmpty()) null else s to (i % 2 == 1) }
    }
}

/**
 * Where a tip goes: the Slow Pixels site's one address for it, which sends people on to the author's tip page. Linking
 * the site's address, never the tip service's, lets the destination change in one place (the site's _redirects).
 */
const val COFFEE_URL = "https://www.slowpixels.com/coffee"

/**
 * Buy me a coffee, from About, as in the other Slow Pixels apps. Never shown unless someone opens it. A code to scan
 * with another phone, and the address in plain words. Nothing here can be tapped: people who pressed the button it once
 * had were surprised to land in a web browser. The app never learns whether anyone tipped.
 */
@Composable
internal fun CoffeePage() {
    // One page, no scroll bar: the code takes the room that's left, so it fits in every language at any text size.
    Column(Modifier.fillMaxSize()) {
        TextMMD(stringResource(R.string.coffee_why, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.bodyLarge, fontSize = 17.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp))
        val code = stringResource(R.string.coffee_code)
        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            QrCode(COFFEE_URL, Modifier.sizeIn(maxWidth = 225.dp, maxHeight = 225.dp).fillMaxSize().semantics { contentDescription = code })
        }
        TextMMD(stringResource(R.string.coffee_scan), style = MaterialTheme.typography.bodyLarge, fontSize = 17.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp))
        // Plain words to type elsewhere, never a link.
        TextMMD(stringResource(R.string.coffee_address), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            fontSize = 19.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 48.dp))
    }
}

/** The QR code's modules for [text], true for black, with no quiet zone. Medium error correction, as phones expect. */
internal fun qrModules(text: String): Array<BooleanArray> {
    val m = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
    return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y).toInt() == 1 } }
}

/**
 * A QR code drawn in whole pixels, black on white with a two-module quiet zone, so every module is the same size and
 * its edges are sharp on E Ink. Drawn once; it never changes.
 */
@Composable
internal fun QrCode(text: String, modifier: Modifier = Modifier) {
    val modules = remember(text) { qrModules(text) }
    Canvas(modifier) {
        val n = modules.size
        val quiet = 2
        val cell = kotlin.math.floor(minOf(size.width, size.height) / (n + 2 * quiet)).coerceAtLeast(1f)
        val side = cell * (n + 2 * quiet)
        val left = kotlin.math.floor((size.width - side) / 2)
        val top = kotlin.math.floor((size.height - side) / 2)
        drawRect(Color.White, Offset(left, top), Size(side, side))
        for (y in 0 until n) for (x in 0 until n) if (modules[y][x]) {
            drawRect(Color.Black, Offset(left + (x + quiet) * cell, top + (y + quiet) * cell), Size(cell, cell))
        }
    }
}
