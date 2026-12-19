package app.kompaktremote

// Copied from Clearcast (android/app/src/main/java/app/clearcast/android/ui/Paging.kt): keep the two in step.

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.foundation.lazy.LazyItemScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * Lists that move a whole screen at a time, as E Ink wants: a swipe (or the
 * ▲ ▼ arrows) turns one page, with no smooth scrolling in between. Pages are
 * measured in pixels, not rows: the row cut off at the bottom is not drawn,
 * and it becomes the top of the next page, so a page never ends mid-row or
 * mid-line and nothing is skipped, however tall the rows are.
 * Even the last page starts on a whole row: just enough blank space is added
 * after the final row for that. The scroll bar's thumb is the screen's share of the whole list, so it keeps
 * one size as you go.
 *
 * A list draws once when it opens. E Ink shows every extra draw, and a second one sent while the panel is still
 * changing waits in line behind it. So the bar's room is decided before the first layout ([barSeen]), and the bar
 * itself is drawn from the list's state in the draw that follows the layout, never through composition.
 */

/**
 * Whether each list (by its place on screen) had a scroll bar when last seen. A list only knows if it overflows once
 * it's laid out, and adding the bar then narrowed every row: a second layout, and text rewrapping on screen. Going by
 * last time gets it right; the first time a list is seen, its row count is the guess, and it's put right if wrong.
 */
private val barSeen = HashMap<Int, Boolean>()

/**
 * Lets a row inside a [PagedColumn] add page breaks of its own: each line of
 * a long text box, so a page never starts on half a line.
 */
class PageBreaks {
    internal var column: androidx.compose.ui.layout.LayoutCoordinates? = null
    internal val extra = androidx.compose.runtime.mutableStateMapOf<Any, List<Pair<Int, Int>>>()

    fun forget(key: Any) { extra.remove(key) }

    /** [lines] are each line's top and height in [coords]. */
    fun report(key: Any, coords: androidx.compose.ui.layout.LayoutCoordinates, lines: List<Pair<Float, Float>>) {
        val c = column ?: return
        if (!c.isAttached || !coords.isAttached) return
        extra[key] = lines.map { (t, h) -> c.localPositionOf(coords, Offset(0f, t)).y.toInt() to h.toInt() }
    }
}

val LocalPageBreaks = androidx.compose.runtime.staticCompositionLocalOf<PageBreaks?> { null }

/**
 * Top of the row or line that crosses the bottom of the page, or null when
 * every unit on the page fits. A unit taller than the page (it starts at the
 * scroll position) is left to the 90% step in [PagedColumn]; it is not a cut.
 */
internal fun pageCutTop(scroll: Int, view: Int, units: Iterable<Pair<Int, Int>>): Int? {
    if (view <= 0) return null
    val bottom = scroll + view
    return units
        .filter { (t, h) -> h > 0 && t > scroll + 1 && t < bottom && t + h > bottom + 1 }
        .minOfOrNull { it.first }
}

/** Rows for a [PagedColumn], written like a lazy list's (item { } and items(list) { }). */
class PagedScope {
    internal data class Row(val key: Any, val content: @Composable () -> Unit)
    internal val rows = mutableListOf<Row>()
    fun item(key: Any? = null, content: @Composable () -> Unit) { rows += Row(key ?: "position:${rows.size}", content) }
    fun <T> items(list: List<T>, key: ((T) -> Any)? = null, content: @Composable (T) -> Unit) {
        for (x in list) item(key?.invoke(x)) { content(x) }
    }
}

/** Capture identities before layout so reordering invalidates page history even at the same count. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class PageItems : LazyListScope {
    val keys = mutableListOf<Any>()
    val emit = mutableListOf<LazyListScope.() -> Unit>()
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val identity = key ?: "position:${keys.size}"
        keys += identity
        emit += { item(identity, contentType, content) }
    }
    override fun items(count: Int, key: ((Int) -> Any)?, contentType: (Int) -> Any?, itemContent: @Composable LazyItemScope.(Int) -> Unit) {
        val base = keys.size
        val identities = List(count) { key?.invoke(it) ?: "position:${base + it}" }
        keys.addAll(identities)
        emit += { items(count, { identities[it] }, contentType, itemContent) }
    }
    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val identity = key ?: "position:${keys.size}"
        keys += identity
        emit += { stickyHeader(identity, contentType, content) }
    }
}

/**
 * A list for screens of a known length (Settings, show and episode pages): all
 * rows are laid out, so the scroll bar is exact.
 * [scrollBar] false leaves the bar off for running text read or written as one piece (the instructions box): it
 * gets the full width, and swipes and a screen reader still turn its pages.
 * [expectBar] leaves room for the bar on the first draw of a page that's nearly always long, and [settled] false says
 * rows are still to come, so the page isn't judged too short for a bar yet.
 */
@Composable
fun PagedColumn(modifier: Modifier = Modifier, scrollBar: Boolean = true, expectBar: Boolean = false, settled: Boolean = true, content: PagedScope.() -> Unit) {
    val sliverPx = with(LocalDensity.current) { Space.PageSliver.roundToPx() }
    val breaks = remember { PageBreaks() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pageJob = remember { arrayOfNulls<Job>(1) }
    fun turn(block: suspend () -> Unit) {
        if (pageJob[0]?.isActive == true) return
        pageJob[0] = scope.launch { withTimeoutOrNull(1_500) { block() } }
    }
    val rows = PagedScope().apply(content).rows
    val layoutKey = Triple(rows.map { it.key }, LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)
    // Each row's top and height, to page by. Plain, not state: filling it in mustn't compose the page again, and
    // [placed] tells the bar's drawing when it changes.
    val tops = remember { HashMap<Any, Pair<Int, Int>>() }
    var placed by remember { mutableIntStateOf(0) }
    DisposableEffect(layoutKey) { onDispose { pageJob[0]?.cancel() } }
    // Blank space after the last row, so the last page can start on a whole row too.
    var extra by remember(layoutKey) { mutableIntStateOf(0) }
    // Where each page turn started, so going back lands exactly on the page you came from.
    val history = remember(layoutKey) { ArrayDeque<Int>() }
    var landed by remember(layoutKey) { mutableIntStateOf(-1) }
    fun forward() = turn {
        val view = scroll.viewportSize
        val sliver = sliverPx
        if (scroll.value != landed) history.clear()
        val from = scroll.value
        val bottom = scroll.value + view
        // Rows, and the lines of any long text box in them.
        val all = tops.values + breaks.extra.values.flatten()
        // The row (or line) cut off at the bottom, nearest the top of the screen... or none: the last page.
        val cut = all.filter { (t, h) -> t + h > bottom + 1 && t > scroll.value }
        val next = cut.minByOrNull { it.first }
            ?: if (all.any { (t, h) -> t + h > bottom + 1 }) (minOf(scroll.maxValue, scroll.value + view * 9 / 10) to 0) // taller than the screen
            else return@turn
        // A sliver of the row above stays at the top, as in Mudita's Phone app, so you can see where you came from.
        val to = if (next.second > 0 && next.first - sliver > scroll.value) next.first - sliver else next.first
        if (to > scroll.maxValue) {
            extra += to - scroll.maxValue
            withTimeoutOrNull(1_000) { snapshotFlow { scroll.maxValue }.first { it >= to - 2 } }
        }
        scroll.scrollTo(to)
        // Only a page turn that moved goes in the history (else the next swipe back would do nothing).
        if (scroll.value != from) history.addLast(from)
        landed = scroll.value
    }
    fun back() = turn {
        val view = scroll.viewportSize
        if (scroll.value == landed && history.isNotEmpty()) {
            scroll.scrollTo(history.removeLast())
            landed = scroll.value
            return@turn
        }
        history.clear()
        val target = scroll.value - view
        if (target <= 0) { scroll.scrollTo(0); return@turn }
        // Line the page up with the top of the row that would be cut off there, unless that row is taller than
        // half the screen (a long text box): then just go back a page, as forward does.
        val row = (tops.values + breaks.extra.values.flatten()).filter { (t, h) -> t < target && target < t + h && h <= view / 2 }.maxByOrNull { it.first }
        scroll.scrollTo(row?.first ?: maxOf(0, scroll.value - view * 9 / 10))
        landed = scroll.value
    }
    val barKey = androidx.compose.runtime.currentCompositeKeyHash
    var hasBar by remember { mutableStateOf(barSeen[barKey] ?: (expectBar || rows.size >= 8)) }
    // Read only through derivedStateOf, in the bar's drawing: nothing here composes the page again.
    val place = remember(layoutKey, sliverPx, settled) { derivedStateOf {
        placed
        val view = scroll.viewportSize
        if (!settled) return@derivedStateOf null
        val units = tops.values.toList() + breaks.extra.values.flatten()
        if (view <= 0 || scroll.maxValue <= 0 || tops.isEmpty()) return@derivedStateOf null
        val starts = pageStarts(units, view, sliverPx)
        if (starts.size <= 1) return@derivedStateOf null
        val (start, span) = pagePlace(starts, scroll.value)
        val more = units.any { (t, h) -> t + h > scroll.value + view + 1 }
        BarPlace(start, span, scroll.value > 0, more || (extra == 0 && scroll.value < scroll.maxValue))
    } }
    if (scrollBar) androidx.compose.runtime.LaunchedEffect(barKey, place) {
        if (!settled) return@LaunchedEffect
        snapshotFlow { if (scroll.viewportSize <= 0) null else place.value != null }.filterNotNull()
            .collect { barSeen[barKey] = it; hasBar = it }
    }
    Row(modifier) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            // The row cut off at the bottom shows as far as it fits, as in Mudita's Phone app, so you can see there's
            // more; the next page starts with it whole.
            Column(Modifier.fillMaxSize().pageSwipes({ forward() }, { back() })
                .then(if (scrollBar) Modifier else Modifier.pageActions({ back() }, { forward() })).verticalScroll(scroll, enabled = false)
                .onPlaced { breaks.column = it }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalPageBreaks provides breaks) {
                rows.forEach { row -> key(row.key) {
                    DisposableEffect(tops, row.key) { onDispose { tops.remove(row.key) } }
                    // A column, as a lazy list's item is: a row may hold a title, a note and a button, stacked.
                    Column(Modifier.fillMaxWidth().onPlaced {
                        val at = it.positionInParent().y.toInt() to it.size.height
                        if (tops.put(row.key, at) != at) placed++
                    }) { row.content() }
                }
                }
                }
                if (extra > 0) Spacer(Modifier.height(with(LocalDensity.current) { extra.toDp() }))
                // Rows that went away (a section hidden) don't count any more.
                tops.keys.retainAll(rows.map { it.key }.toSet())
            }
        }
        if (scrollBar && hasBar) Bar({ place.value }, { back() }, { forward() })
    }
}

/**
 * A lazy list (feeds, a show's episodes, transcripts) paged the same way. [scrollBar] false leaves the bar off
 * for running text (the transcript), as [PagedColumn]'s does.
 * Rows not seen yet are taken to be the average height of those seen, so the
 * thumb settles after the first page and stays put.
 */
@Composable
fun PagedLazyColumn(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), onUserPage: () -> Unit = {}, edgePadding: androidx.compose.ui.unit.Dp = 0.dp,
                    home: Int? = null, hideCutRow: Boolean = false, lineBottoms: Map<Int, IntArray>? = null, scrollBar: Boolean = true,
                    content: LazyListScope.() -> Unit) {
    val sliverPx = with(LocalDensity.current) { Space.PageSliver.roundToPx() }
    val pageItems = PageItems().apply(content)
    val layoutKey = Triple(pageItems.keys.toList(), LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)
    val scope = rememberCoroutineScope()
    val pageJob = remember { arrayOfNulls<Job>(1) }
    fun turn(block: suspend () -> Unit) {
        if (pageJob[0]?.isActive == true) return
        pageJob[0] = scope.launch { withTimeoutOrNull(1_500) { block() } }
    }
    val sizes = remember(layoutKey) { mutableMapOf<Int, Int>() }
    DisposableEffect(layoutKey) { onDispose { pageJob[0]?.cancel() } }
    // Blank space after the last row, so the last page can start on a whole row too.
    var extra by remember(layoutKey) { mutableIntStateOf(0) }
    suspend fun room(px: Int) {
        if (px <= extra) return
        extra = px
        // px → dp → px can come back a pixel short; allow for it so this never waits forever.
        withTimeoutOrNull(1_000) { snapshotFlow { state.layoutInfo.afterContentPadding }.first { it >= px - 2 } }
    }
    suspend fun forwardPage() {
        val info = state.layoutInfo
        for (row in info.visibleItemsInfo) sizes[row.index] = row.size
        val end = info.viewportEndOffset
        val view = end - info.viewportStartOffset
        val total = info.totalItemsCount
        val last = info.visibleItemsInfo.lastOrNull() ?: return
        // The row cut off at the bottom, or else the first one below the screen.
        val cut = info.visibleItemsInfo.firstOrNull { it.offset + it.size > end + 1 }
        val target = cut?.index ?: (last.index + 1)
        if (target >= total) return // the last page
        if (cut != null && cut.index == state.firstVisibleItemIndex) return state.scrollBy(view * 0.9f).let {} // taller than the screen
        val sliver = if (hideCutRow) 0 else sliverPx
        val avg = sizes.values.average().toFloat().takeIf { !it.isNaN() } ?: last.size.toFloat()
        val rest = (target until total).sumOf { (sizes[it]?.toFloat() ?: avg).toDouble() }.toInt()
        room(view - rest)
        state.scrollToItem(target, info.beforeContentPadding)
        // Rows not measured yet turned out shorter than guessed: make the rest of the room and land again.
        if (state.firstVisibleItemIndex != target || state.firstVisibleItemScrollOffset != info.beforeContentPadding) {
            room(extra + view)
            state.scrollToItem(target, info.beforeContentPadding)
            val l = state.layoutInfo
            val lastRow = l.visibleItemsInfo.lastOrNull()
            if (lastRow != null && lastRow.index == total - 1) extra = maxOf(0, l.viewportEndOffset - (lastRow.offset + lastRow.size))
        }
        // A sliver of the row above stays at the top, as in Mudita's Phone app (not in the transcript, which shows
        // whole lines only).
        if (sliver > 0 && target > 0) state.scrollBy(-sliver.toFloat())
    }
    suspend fun backPage() {
        val info = state.layoutInfo
        val view = info.viewportEndOffset - info.viewportStartOffset
        state.scrollBy(-view.toFloat())
        // Line up with the top of the row cut off there (not for a row taller than half the screen).
        val top = state.layoutInfo.visibleItemsInfo.firstOrNull()
        if (state.firstVisibleItemScrollOffset > 0 && state.canScrollBackward && top != null && top.size <= view / 2)
            state.scrollToItem(state.firstVisibleItemIndex, info.beforeContentPadding)
    }
    // Where each page turn started, so going back lands exactly on the page you came from.
    val history = remember(layoutKey) { ArrayDeque<Pair<Int, Int>>() }
    var landed by remember(layoutKey) { androidx.compose.runtime.mutableStateOf(-1 to -1) }
    fun here() = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
    fun forward() = turn {
        onUserPage()
        if (here() != landed) history.clear()
        val from = here()
        forwardPage()
        if (here() != from) { history.addLast(from); landed = here() }
    }
    fun back() = turn {
        onUserPage()
        if (here() == landed && history.isNotEmpty()) {
            val (i, off) = history.removeLast()
            state.scrollToItem(i, off)
            landed = here()
            return@turn
        }
        history.clear()
        backPage()
        landed = here()
    }
    // Opened near the end (a chapter list showing a late chapter), the list stops at its bottom edge and slices
    // the top row: add the end room then too, so the first page starts on a whole row.
    suspend fun wholeTopRow() {
        val first = state.layoutInfo.visibleItemsInfo.firstOrNull() ?: return
        val hidden = state.firstVisibleItemScrollOffset
        if (edgePadding == 0.dp && hidden > 0 && !state.canScrollForward && first.index + 1 < state.layoutInfo.totalItemsCount) {
            room(extra + first.size - hidden)
            state.scrollToItem(first.index + 1)
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.size }.first { it > 0 }
        wholeTopRow()
    }
    // Left untouched for 5 s away from [home] (the chapter you're on), the list comes back to it in one jump,
    // with it second from the top as when the list opens. Any touch on the list starts the wait again. Touches are
    // counted in a flow, not in state: a swipe is a stream of them, and each one recomposed the whole list.
    val touches = remember { MutableStateFlow(0) }
    androidx.compose.runtime.LaunchedEffect(home, layoutKey) {
        val h = home ?: return@LaunchedEffect
        touches.collectLatest {
            kotlinx.coroutines.delay(5_000)
            val info = state.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == h }
            if (row != null && row.offset >= info.viewportStartOffset - 1 && row.offset + row.size <= info.viewportEndOffset + 1) return@collectLatest
            pageJob[0]?.cancel()
            turn {
                state.scrollToItem(maxOf(0, h - 1))
                wholeTopRow()
                history.clear()
                landed = here()
            }
        }
    }
    val barKey = androidx.compose.runtime.currentCompositeKeyHash
    var hasBar by remember { mutableStateOf(barSeen[barKey] ?: (pageItems.keys.size >= 6)) }
    val cutSliver = if (hideCutRow) 0 else sliverPx
    // Keyed like [sizes], so it always fills in the map the page turns read. layoutInfo is new after every layout, so
    // it's read through derivedStateOf, and only in the bar's drawing: read in composition, every layout recomposed
    // the list, which handed LazyColumn its rows anew and laid it out again: a frame every vsync, with nothing on
    // screen changing (about 45 a second on the Kompakt, idle on Home).
    val place = remember(state, layoutKey, cutSliver) { derivedStateOf { barPlace(state, sizes, cutSliver) } }
    if (scrollBar) androidx.compose.runtime.LaunchedEffect(barKey) {
        snapshotFlow { if (state.layoutInfo.totalItemsCount == 0) null else state.canScrollForward || state.canScrollBackward }.filterNotNull()
            .collect { barSeen[barKey] = it; hasBar = it }
    }
    // A different list (another tab, a section added) starts without the end room.
    // (Not when the list first fills in: that's the same list.)
    val total = pageItems.keys.size
    val lastTotal = remember { intArrayOf(0) }
    androidx.compose.runtime.LaunchedEffect(total) {
        if (lastTotal[0] != 0 && lastTotal[0] != total) extra = 0
        lastTotal[0] = total
    }
    Row(modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touches.value++ }
        }
    }) {
        val listMod = Modifier.weight(1f).fillMaxHeight().pageSwipes({ forward() }, { back() })
            .then(if (scrollBar) Modifier else Modifier.pageActions({ back() }, { forward() }))
            .then(if (hideCutRow) Modifier.clipCutRow(state, lineBottoms) else Modifier)
        LazyColumn(listMod, state = state, userScrollEnabled = false,
            contentPadding = PaddingValues(top = edgePadding, bottom = edgePadding + with(LocalDensity.current) { extra.toDp() }), content = { pageItems.emit.forEach { it() } })
        if (scrollBar && hasBar) Bar({ place.value }, { back() }, { forward() })
    }
}

/** Where a [PagedLazyColumn]'s thumb starts and its span, and whether there's a page back or more ahead. */
private data class BarPlace(val start: Float, val span: Float, val canBack: Boolean, val more: Boolean)

/**
 * The scroll bar of a lazy list, or null when it fits on one page. Notes the height of each row on screen in
 * [sizes] on the way.
 */
private fun barPlace(state: LazyListState, sizes: MutableMap<Int, Int>, sliver: Int): BarPlace? {
    val info = state.layoutInfo
    for (it in info.visibleItemsInfo) sizes[it.index] = it.size
    val total = info.totalItemsCount
    if (total <= 0 || !(state.canScrollForward || state.canScrollBackward)) return null
    sizes.keys.retainAll { it < total }
    val avg = sizes.values.average().toFloat().coerceAtLeast(1f)
    fun height(i: Int) = (sizes[i]?.toFloat() ?: avg).toInt()
    // Rows not seen yet count as the average row, so the pages (and the thumb) settle after the first page.
    var top = 0
    val units = List(total) { i -> val h = height(i); (top to h).also { top += h } }
    val above = (0 until state.firstVisibleItemIndex).sumOf { height(it) } + state.firstVisibleItemScrollOffset
    // More to come only while a row is cut off at the bottom or below it (not just blank room).
    val more = info.visibleItemsInfo.any { it.offset + it.size > info.viewportEndOffset + 1 } || (info.visibleItemsInfo.lastOrNull()?.index ?: 0) < total - 1
    val (start, span) = pagePlace(pageStarts(units, info.viewportEndOffset - info.viewportStartOffset, sliver), above)
    return BarPlace(start, span, state.canScrollBackward, more)
}

/**
 * Where each page starts when you swipe down from the top: at the row (or line) the page before cuts off,
 * or 9/10 of a page on past a row taller than the screen, as a page turn does. [units] are (top, height).
 */
internal fun pageStarts(units: List<Pair<Int, Int>>, view: Int, sliver: Int = 0): IntArray {
    if (view <= 0 || units.isEmpty()) return intArrayOf(0)
    val sorted = units.sortedBy { it.first }
    val end = sorted.maxOf { it.first + it.second }
    val starts = ArrayList<Int>().apply { add(0) }
    var at = 0
    var i = 0
    while (starts.size < 5_000) {
        val bottom = at + view
        while (i < sorted.size && sorted[i].first <= at) i++
        var j = i
        while (j < sorted.size && sorted[j].first + sorted[j].second <= bottom + 1) j++
        val next = when {
            j < sorted.size -> sorted[j].first.let { t -> if (t - sliver > at) t - sliver else t }
            sorted.any { (t, h) -> t <= at && t + h > bottom + 1 } -> minOf(at + view * 9 / 10, end - view)
            else -> break
        }
        if (next <= at) break
        starts += next
        at = next
    }
    return starts.toIntArray()
}

/**
 * The thumb as Mudita draws it: one page's share of the bar (two pages, half; ten pages, a tenth), the same
 * size the whole way down, moving one thumb-length per page and touching the bottom on the last page.
 * Returns where it starts (0 to 1 − span) and its span.
 */
internal fun pagePlace(starts: IntArray, at: Int): Pair<Float, Float> {
    val n = starts.size
    if (n <= 1) return 0f to 1f
    val i = starts.indexOfLast { it <= at + 1 }.coerceAtLeast(0)
    // Between two page starts (going back lines up on a row, not always a page start): part of the way.
    val part = if (i < n - 1) ((at - starts[i]).toFloat() / (starts[i + 1] - starts[i])).coerceIn(0f, 1f) else 0f
    val span = 1f / n
    return ((i + part) * span).coerceIn(0f, 1f - span) to span
}

/**
 * The row that crosses the bottom of the page is not drawn, so a list never ends mid-line. A row that reports
 * its lines ([lineBottoms]: how far each line's bottom is above the row's bottom) keeps the lines that fit, so a long passage
 * fills the page to its last whole line instead of leaving a gap.
 * [LazyListItemInfo.offset] is in the same coordinates as [LazyListLayoutInfo.viewportStartOffset].
 */
private fun Modifier.clipCutRow(state: LazyListState, lineBottoms: Map<Int, IntArray>? = null): Modifier = drawWithContent {
    val info = state.layoutInfo
    val start = info.viewportStartOffset
    val end = info.viewportEndOffset
    val cut = info.visibleItemsInfo.firstOrNull { it.offset > start + 1 && it.offset + it.size > end + 1 }
    val fits = cut?.let { c -> lineBottoms?.get(c.index)?.map { c.size - it }?.lastOrNull { c.offset + it <= end } ?: 0 } ?: 0
    val bottom = if (cut == null) size.height else (cut.offset + fits - start).toFloat().coerceIn(0f, size.height)
    // A row that reports its lines and starts above the page (the transcript, centred on the line being read)
    // shows from its first whole line, so the top doesn't begin on half a line either.
    val over = info.visibleItemsInfo.firstOrNull { it.offset < start - 1 && it.offset + it.size > start }
    val firstWhole = over?.let { o -> lineBottoms?.get(o.index)?.map { o.offset + o.size - it }?.firstOrNull { it >= start } }
    val top = firstWhole?.let { (it - start).toFloat().coerceIn(0f, bottom) } ?: 0f
    if (cut == null && top == 0f) drawContent()
    else {
        val canvas = this
        clipRect(top = top, bottom = bottom) { canvas.drawContent() }
        if (top > 0f) drawRect(Color.White, size = Size(size.width, top))
        if (bottom < size.height) drawRect(Color.White, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
    }
}

/**
 * Mudita's scroll bar: ▲, an outlined track with a black thumb, ▼. An arrow is solid while there's a page that
 * way and faint, finely hatched, at the end, as in the Phone and Contacts apps; each one turns a page.
 * [place] is read as it draws, after the list's layout: the bar is right in the list's first draw, and a page turn
 * redraws it without composing anything. Null while the list is still finding out: the bar keeps its room, undrawn.
 */
@Composable
private fun Bar(place: () -> BarPlace?, onBack: () -> Unit, onForward: () -> Unit) {
    Column(Modifier.padding(end = Space.GutterEnd).width(48.dp).fillMaxHeight().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Arrow(up = true, enabled = { place()?.canBack }, onClick = onBack)
        Box(Modifier.weight(1f).padding(vertical = 8.dp).width(9.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val p = place() ?: return@Canvas
                val w = size.width
                val r = CornerRadius(w / 2)
                drawRoundRect(Color.Black, cornerRadius = r, style = Stroke(1.5.dp.toPx()))
                val thumb = p.span.coerceIn(0f, 1f)
                // Never shorter than a fingertip's glance, and placed so the last page always touches the bottom.
                val h = maxOf(size.height * thumb, minOf(size.height, 20.dp.toPx()))
                val top = if (thumb >= 1f) 0f else (p.start / (1f - thumb)).coerceIn(0f, 1f) * (size.height - h)
                drawRoundRect(Color.Black, topLeft = Offset(0f, top), size = Size(w, h), cornerRadius = r)
            }
        }
        Arrow(up = false, enabled = { place()?.more }, onClick = onForward)
    }
}

/** [enabled] is null while the list is still finding out: nothing is drawn yet. At the end, a tap does nothing. */
@Composable
private fun Arrow(up: Boolean, enabled: () -> Boolean?, onClick: () -> Unit) {
    val label = androidx.compose.ui.res.stringResource(if (up) R.string.page_previous else R.string.page_next)
    Box(Modifier.size(48.dp).semantics {
        contentDescription = label
        if (enabled() != true) disabled()
    }.clickable(role = Role.Button) { if (enabled() == true) onClick() }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(width = 18.dp, height = 11.dp)) {
            val on = enabled() ?: return@Canvas
            val p = Path().apply {
                if (up) { moveTo(size.width / 2, 0f); lineTo(size.width, size.height); lineTo(0f, size.height) }
                else { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height) }
                close()
            }
            if (on) drawPath(p, Color.Black)
            else clipPath(p) {
                // Nowhere to go: fine vertical hatching, light, like Mudita's.
                var x = 0f
                while (x < size.width) { drawLine(Color.Black.copy(alpha = 0.45f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f); x += 2.5f }
            }
        }
    }
}

/** One page per swipe: up for the next, down for the one before. Nothing moves while the finger does. */
@Composable
private fun Modifier.pageSwipes(forward: () -> Unit, back: () -> Unit): Modifier {
    val ahead by rememberUpdatedState(forward)
    val previous by rememberUpdatedState(back)
    return pointerInput(Unit) {
    var total = 0f
    val min = 24.dp.toPx()
    detectVerticalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = { if (total < -min) ahead() else if (total > min) previous() },
        onDragCancel = { total = 0f },
    ) { change, dy -> change.consume(); total += dy }
}

}

/**
 * Without the scroll bar there are no ▲ ▼ keys, so the list itself offers the page turns to a screen reader.
 */
private fun Modifier.pageActions(back: () -> Unit, forward: () -> Unit): Modifier = semantics {
    customActions = listOf(
        CustomAccessibilityAction(Words.of(R.string.page_previous)) { back(); true },
        CustomAccessibilityAction(Words.of(R.string.page_next)) { forward(); true },
    )
}
