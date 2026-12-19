package app.kompaktremote

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.mudita.mmd.ThemeMMD
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD
import kotlinx.coroutines.launch
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private lateinit var remote: Remote

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        remote = Remote(applicationContext)
        setContent { ThemeMMD { App(remote) } }
    }

    override fun onStart() { super.onStart(); remote.startDiscovery(); remote.resume() }
    override fun onStop() { super.onStop(); remote.stopDiscovery(); remote.pause() }
    override fun onDestroy() { super.onDestroy(); if (isFinishing) remote.close() }

    /** The side buttons change the TV's volume while the remote is showing. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (remote.current.value == null) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> remote.press(Companion.Button.VolumeUp)
            KeyEvent.KEYCODE_VOLUME_DOWN -> remote.press(Companion.Button.VolumeDown)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }
}

/** The remote, for small pieces (buttons) that read a setting. */
private val LocalRemote = androidx.compose.runtime.staticCompositionLocalOf<Remote> { error("no remote") }

@Composable
fun App(remote: Remote) = androidx.compose.runtime.CompositionLocalProvider(LocalRemote provides remote) { AppContent(remote) }

@Composable
private fun AppContent(remote: Remote) {
    val current by remote.current.collectAsState()
    val pairing by remote.pairing.collectAsState()
    Column(Modifier.fillMaxSize().background(Color.White).systemBarsPadding()) {
        when {
            pairing != null -> PinScreen(remote, pairing!!)
            current != null -> RemoteScreen(remote, current!!)
            else -> TvList(remote)
        }
    }
}

/**
 * The header, as in Mudita's own apps (SMS, Notes, Phone): a bold title on the
 * left, plain icons on the right, and a thick rule underneath.
 */
@Composable
internal fun Header(title: String, onBack: (() -> Unit)? = null, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = if (onBack != null) 0.dp else 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) BackSlot(onBack)
        TextMMD(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontSize = 26.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
    Box(Modifier.fillMaxWidth().height(3.dp).background(Color.Black))
}


/** MuditaOS's ←, 64 dp wide so the title starts where Mudita's does; nothing shows while it's pressed. */
@Composable
private fun BackSlot(onBack: () -> Unit) {
    val back = stringResource(R.string.back)
    Box(Modifier.width(64.dp).fillMaxHeight()
        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
            role = Role.Button, onClick = onBack)
        .semantics { contentDescription = back }, contentAlignment = Alignment.CenterStart) {
        // A long, thin arrow (35 × 31 px, 3 px lines), 25 px from the edge.
        androidx.compose.foundation.Canvas(Modifier.padding(start = 19.dp).size(width = 26.dp, height = 23.dp)) {
            val w = 2.25.dp.toPx()
            val mid = size.height / 2
            val cap = androidx.compose.ui.graphics.StrokeCap.Square
            drawLine(Color.Black, androidx.compose.ui.geometry.Offset(w / 2, mid), androidx.compose.ui.geometry.Offset(size.width, mid), w, cap)
            drawLine(Color.Black, androidx.compose.ui.geometry.Offset(w / 2, mid), androidx.compose.ui.geometry.Offset(mid, w / 2), w, cap)
            drawLine(Color.Black, androidx.compose.ui.geometry.Offset(w / 2, mid), androidx.compose.ui.geometry.Offset(mid, size.height - w / 2), w, cap)
        }
    }
}

/** The dotted line Mudita's lists use between rows. */
@Composable
internal fun Dotted(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(1.dp)) {
        // Fine dots, as in Mudita's own lists: one pixel high, short dots, slightly wider gaps.
        drawLine(Color(0xFF444444), androidx.compose.ui.geometry.Offset(0f, 0.5f), androidx.compose.ui.geometry.Offset(size.width, 0.5f),
            strokeWidth = 1f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2f, 3f)))
    }
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) {
    TextMMD(text, style = MaterialTheme.typography.bodyLarge, modifier = modifier.padding(horizontal = 20.dp, vertical = 10.dp))
}

/**
 * Apple TVs on this Wi‑Fi: tap one to pair (the first time) or control it.
 * Says plainly what's going on for someone who doesn't know how it works:
 * how to start the first time, and what to do when their Apple TV isn't here
 * (another network, away from home).
 */
@Composable
private fun TvList(remote: Remote) {
    val tvs by remote.tvs.collectAsState()
    val status by remote.status.collectAsState()
    Header(stringResource(R.string.remote))
    val paired = remember(tvs) { remote.pairedNames() }
    val missing = paired.filter { name -> tvs.none { it.name == name } }
    // Give the Wi‑Fi a few seconds to answer before saying something isn't here (at home it's usually found in one).
    var searched by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(5000); searched = true }
    val awayFromAll = paired.isNotEmpty() && missing.size == paired.size
    // A page at a time, like every list here; a heading stays with the sentence after it.
    Scrolling {
        when {
            // First time: what the app does, and the three steps to start.
            paired.isEmpty() -> {
                item { Column { Heading(stringResource(R.string.list_intro_title)); Note(stringResource(R.string.list_intro)) } }
                item { Note(stringResource(R.string.list_steps)) }
                if (tvs.isEmpty()) item { Note(stringResource(if (searched) R.string.list_none_found else R.string.list_looking)) }
            }
            // Away: the paired Apple TV isn't on this network.
            awayFromAll && !searched -> item {
                Note(if (missing.size == 1) stringResource(R.string.looking_for, missing[0]) else stringResource(R.string.looking_for_yours))
            }
            awayFromAll -> {
                val one = missing.singleOrNull()
                item {
                    Column {
                        Heading(if (one != null) stringResource(R.string.away_title, one) else stringResource(R.string.away_title_yours))
                        Note(stringResource(R.string.away_body))
                    }
                }
                if (tvs.isEmpty()) item { Note(stringResource(R.string.away_no_other)) }
                else item { Note(if (one != null) stringResource(R.string.away_or_pair, one) else stringResource(R.string.away_or_pair_yours)) }
            }
            // A paired Apple TV is here, just not the one used last: pick it.
            else -> item { Heading(stringResource(R.string.choose_tv)) }
        }
        for (tv in tvs) item("tv:${tv.name}:${tv.host}") {
            Column {
                Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(role = Role.Button) { remote.use(tv) }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        TextMMD(tv.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        TextMMD(stringResource(if (remote.isPaired(tv)) R.string.paired else R.string.tap_to_pair), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Dotted(Modifier.padding(horizontal = 20.dp))
            }
        }
        if (status.isNotEmpty()) item { Note(status) }
    }
}

/** A short bold line that heads a few sentences of explanation. */
@Composable
private fun Heading(text: String) {
    TextMMD(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 2.dp).semantics { heading() })
}

/** The code the Apple TV shows, typed once to pair. */
@Composable
private fun PinScreen(remote: Remote, tv: Tv) {
    val status by remote.status.collectAsState()
    var pin by remember { mutableStateOf("") }
    BackHandler { remote.cancelPairing() }
    Header(stringResource(R.string.pair_with, tv.name), onBack = { remote.cancelPairing() })
    Note(stringResource(R.string.pin_note))
    TextFieldMMD(value = pin, onValueChange = { v -> pin = v.filter { it.isDigit() }.take(4) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        placeholder = { TextMMD(stringResource(R.string.code)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    // Until all four digits are in, Pair is pale and can't be used (MMD's own look for it).
    ButtonMMD(onClick = { remote.finishPairing(pin) }, enabled = pin.length == 4,
        modifier = Modifier.fillMaxWidth().padding(16.dp)) { TextMMD(stringResource(R.string.pair)) }
    OutlinedButtonMMD(onClick = { remote.cancelPairing() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { TextMMD(stringResource(R.string.cancel)) }
    if (status.isNotEmpty()) Note(status)
}

/** A short vibration when it's turned on in Settings (no permission needed: the view's own haptics). */
private fun android.view.View.buzz(on: Boolean, kind: Int) {
    @Suppress("DEPRECATION")
    if (on) performHapticFeedback(kind, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
}

/** How long a pressed button stays dark at least, so E Ink has time to show it. */
private const val PRESSED_MS = 150L

/** How long a finger stays still before a press becomes a hold (Select's options, TV's Control Center). */
private const val HOLD_MS = 450L

/** The remote's pages; Back goes to the one it came from. */
private enum class Page(@androidx.annotation.StringRes val title: Int) {
    Main(R.string.remote), More(R.string.menu), Power(R.string.power), Settings(R.string.settings), Device(R.string.apple_tv),
    Forget(R.string.forget_pairing), Advanced(R.string.advanced), Help(R.string.gestures), Keyboard(R.string.keyboard),
    Log(R.string.debug_log), About(R.string.about), Touchpad(R.string.touchpad),
    Privacy(R.string.doc_privacy_title), Terms(R.string.doc_terms_title), Licences(R.string.doc_licences_title), Coffee(R.string.coffee),
}

/**
 * The remote, laid out like Apple's iPhone remote: mute, the Apple TV's name
 * (it opens the menu) and power along the top; the touch surface with −10,
 * Info, Captions and +10 along its bottom; Back, TV and Play/Pause below. Nothing moves or
 * animates, for E Ink.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.RemoteScreen(remote: Remote, tv: Tv) {
    val k = remote.controller
    val link by k.link.collectAsState()
    val notice by k.notice.collectAsState()
    val power by k.power.collectAsState()
    val mute by k.mute.collectAsState()
    val prompt by k.prompt.collectAsState()
    var stack by remember { mutableStateOf(listOf(Page.Main)) }
    val page = stack.last()
    fun go(p: Page) { stack = stack + p }
    fun back() { stack = if (stack.size > 1) stack.dropLast(1) else stack }
    fun home() { stack = listOf(Page.Main) }
    // The Apple TV opening a text field brings up the keyboard, but only over the remote itself (never over a menu).
    val autoKeyboard = page == Page.Main && prompt != null
    val closeKeyboard = { prompt?.let { k.dismissPrompt(it) }; if (page == Page.Keyboard) back() }
    BackHandler {
        when {
            autoKeyboard || page == Page.Keyboard -> closeKeyboard()
            page != Page.Main -> back()
            else -> remote.disconnect()
        }
    }
    // Mudita's ← at the top left goes back one step, as the phone's back key does.
    if (page != Page.Main) Header(stringResource(page.title), onBack = { if (page == Page.Keyboard) closeKeyboard() else back() })
    when (page) {
        Page.More -> return MorePage(remote, power, ::go) { home() }
        Page.Power -> return PowerPage(remote, power) { home() }
        Page.Settings -> return SettingsPage(remote, tv, ::go)
        Page.Device -> return DevicePage(remote, tv, ::go)
        Page.Forget -> return ForgetPage(remote, tv) { back() }
        Page.Advanced -> return AdvancedPage(remote, ::go)
        Page.Log -> return LogPage()
        Page.Help -> return HelpPage()
        Page.About -> return AboutPage(onDocument = { go(when (it) { Document.Privacy -> Page.Privacy; Document.Terms -> Page.Terms; Document.Licences -> Page.Licences }) },
            onCoffee = { go(Page.Coffee) })
        Page.Privacy -> return DocumentPage(Document.Privacy)
        Page.Terms -> return DocumentPage(Document.Terms)
        Page.Licences -> return DocumentPage(Document.Licences)
        Page.Coffee -> return CoffeePage()
        Page.Touchpad -> return TouchpadPage(remote)
        Page.Keyboard -> {
            androidx.compose.runtime.key(prompt ?: "manual") { KeyboardScreen(remote, prompt, onDone = closeKeyboard) }
            return
        }
        Page.Main -> {}
    }
    // Top: the app's name, then mute, power and the menu (Mudita's sliders icon).
    Header(stringResource(R.string.remote)) {
        run {
            // Mute keeps the last confirmed look while a change is under way (no flash), and ignores taps meanwhile.
            // Muted is the crossed speaker, in black: the cross says it. Pale means it can't be used (offline, or a TV
            // whose volume the Apple TV doesn't control).
            val confirmed = remember { arrayOfNulls<Boolean>(1) }
            when (mute) { Mute.Muted -> confirmed[0] = true; is Mute.Unmuted -> confirmed[0] = false; Mute.Disconnected -> confirmed[0] = null; else -> {} }
            val shownMuted = confirmed[0]
            val muteGlyph = if (shownMuted == true) Glyph.SpeakerMuted else Glyph.Speaker
            TopIcon(muteGlyph, stringResource(R.string.mute),
                state = muteValue(mute),
                faded = mute is Mute.Unavailable || mute == Mute.Disconnected,
                mark = if (mute is Mute.Unknown) "?" else "",
                enabled = mute !is Mute.Unavailable && mute !is Mute.Pending) {
                when (mute) {
                    is Mute.Unmuted, Mute.Muted, is Mute.Unknown -> k.toggleMute()
                    Mute.Disconnected -> remote.retry()
                    else -> {}
                }
            }
            // Power, like mute: while Sleep or Wake waits for the Apple TV, the icon keeps its last confirmed look
            // (no "…", no flash) and ignores taps. Awake is black, asleep or offline pale; "?" only when truly unknown.
            val awake = remember { arrayOfNulls<Boolean>(1) }
            when (power) { Power.Awake -> awake[0] = true; Power.Asleep -> awake[0] = false; Power.Disconnected -> awake[0] = null; else -> {} }
            TopIcon(Glyph.Power, stringResource(R.string.power), state = powerValue(power), faded = awake[0] != true,
                mark = if (power is Power.Unknown) "?" else "", enabled = power !is Power.Pending) {
                when (power) {
                    Power.Awake -> k.setPower(false)
                    Power.Asleep -> k.setPower(true)
                    is Power.Unknown -> go(Page.Power) // explicit Sleep and Wake
                    Power.Disconnected -> remote.retry()
                    is Power.Pending -> {}
                }
            }
            TopIcon(Glyph.Sliders, stringResource(R.string.menu), faded = false, mark = "") { go(Page.More) }
        }
    }
    if (autoKeyboard) {
        // A sheet for each field: a new field on the Apple TV starts a fresh one (nothing typed is carried over).
        androidx.compose.runtime.key(prompt) { KeyboardScreen(remote, prompt, onDone = closeKeyboard) }
        return
    }
    // Quiet when all is well: "Connecting…" only if it takes a while, nothing before the first attempt,
    // so opening the app doesn't redraw the line two or three times on E Ink.
    var slow by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(link) { slow = false; if (link == Link.Connecting) { kotlinx.coroutines.delay(1500); slow = true } }
    val connecting = stringResource(R.string.connecting)
    val retry = stringResource(R.string.tap_to_retry)
    val status = when (val l = link) {
        Link.Connecting -> if (slow) connecting else ""
        is Link.Failed -> l.message + if (l.wrongTv) "" else " $retry"
        Link.Idle -> ""
        Link.Connected -> notice
    }
    // One line of fixed height, so a message never moves the surface (24dp: room for one line, no more).
    Box(Modifier.fillMaxWidth().height(24.dp).clickable(enabled = status.isNotEmpty()) {
        if (link !is Link.Connected) remote.retry() else if (notice.isNotEmpty()) k.clearNotice()
    }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        if (status.isNotEmpty()) TextMMD(status, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    TouchSurface(remote, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp)) { go(Page.Keyboard) }
    // Back, TV (a tap goes home; holding it opens Control Center, as on the Siri Remote) and Play/Pause.
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val controlCenter = stringResource(R.string.control_center)
        RemoteButton(Glyph.Back, stringResource(R.string.back), Modifier.weight(1f)) { remote.press(Companion.Button.Menu) }
        RemoteButton(Glyph.Tv, stringResource(R.string.btn_tv), Modifier.weight(1f), holdLabel = controlCenter,
            onHold = { k.hold(Companion.Button.Home, controlCenter) }) { remote.press(Companion.Button.Home) }
        RemoteButton(Glyph.PlayPause, stringResource(R.string.btn_play_pause), Modifier.weight(1f)) { remote.press(Companion.Button.PlayPause) }
    }
}


/**
 * Off, or can't be used now, is pale everywhere on the remote: the sign most people already know from other apps
 * (the author, Dec 2, after trying Mudita's dotted outlines in 1.1.0: "it needs to sort of ride that line between apple and
 * mudita"). Mudita's guidelines prefer a dotted outline to grey; this is his informed choice.
 */
private const val PALE = 0.3f

/** A header icon: a 48dp target, a 28dp glyph. [state] is read out after the name ("Mute, Muted"). */
@Composable
private fun TopIcon(
    glyph: Glyph, description: String, faded: Boolean, mark: String, enabled: Boolean = true,
    state: String? = null, ink: Color = Color.Black, onClick: () -> Unit,
) {
    Box(Modifier.size(48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics {
            contentDescription = description
            if (state != null) stateDescription = state
        }, contentAlignment = Alignment.Center) {
        // Pale only for "off" (unavailable, offline, asleep); a busy icon keeps its look.
        Box(Modifier.alpha(if (faded) PALE else 1f)) { GlyphIcon(glyph, 28.dp, ink) }
        if (mark.isNotEmpty()) TextMMD(mark, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

/**
 * A row: a bold label, and its value on the right, on one baseline. Tappable
 * when [onClick] is given. [plain] (a regular-weight label) marks a read-only
 * row, as in Advanced's diagnostics.
 */
@Composable
internal fun Item(label: String, value: String? = null, detail: String? = null, plain: Boolean = false, onClick: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().heightIn(min = 57.dp)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .semantics(mergeDescendants = true) {}
        .padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.Center) {
        Row {
            TextMMD(label, style = MaterialTheme.typography.titleMedium, fontWeight = if (plain) FontWeight.Normal else FontWeight.Bold,
                modifier = Modifier.weight(1f).alignByBaseline())
            if (value != null) TextMMD(value, style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End, modifier = Modifier.padding(start = 12.dp).widthIn(max = 180.dp).alignByBaseline())
        }
        if (!detail.isNullOrEmpty()) TextMMD(detail, style = MaterialTheme.typography.bodyMedium)
    }
    Dotted(Modifier.padding(horizontal = 20.dp))
}

/** A list that turns a page per swipe, with Mudita's scroll bar when it runs over a page (see Paging.kt). */
@Composable
internal fun Scrolling(content: PagedScope.() -> Unit) = PagedColumn(Modifier.fillMaxSize(), content = content)

@Composable
private fun captionValue(c: Captions) = when (c) {
    is Captions.Mode -> captionName(c.code)
    Captions.Checking -> stringResource(R.string.checking)
    Captions.Switching -> stringResource(R.string.switching)
    is Captions.Unknown -> stringResource(R.string.unknown)
    is Captions.Unavailable -> stringResource(R.string.unavailable)
    Captions.Disconnected -> stringResource(R.string.offline)
}

private fun Controller.tapCaptions() = when (captions.value) {
    Captions.Checking, Captions.Switching, is Captions.Unavailable -> {}
    else -> pressCaptions()
}

@Composable
private fun powerValue(p: Power) = when (p) {
    Power.Awake -> stringResource(R.string.awake)
    Power.Asleep -> stringResource(R.string.asleep)
    is Power.Pending -> stringResource(if (p.toAwake) R.string.waking else R.string.sleeping)
    is Power.Unknown -> stringResource(R.string.unknown)
    Power.Disconnected -> stringResource(R.string.offline)
}

@Composable
private fun muteValue(m: Mute) = when (m) {
    Mute.Muted -> stringResource(R.string.muted)
    is Mute.Unmuted -> stringResource(R.string.sound_on, (m.level * 100).toInt())
    is Mute.Pending -> stringResource(if (m.toMuted) R.string.muting else R.string.unmuting)
    is Mute.Unknown -> stringResource(R.string.unknown)
    is Mute.Unavailable -> stringResource(R.string.unavailable)
    Mute.Disconnected -> stringResource(R.string.offline)
}

/** Short actions only. */
@Composable
private fun MorePage(remote: Remote, power: Power, go: (Page) -> Unit, home: () -> Unit) {
    val k = remote.controller
    val captions by k.captions.collectAsState()
    val note by k.captionNote.collectAsState()
    // Reading the caption setting changes nothing, so it's asked for each time More opens.
    androidx.compose.runtime.LaunchedEffect(Unit) { k.checkCaptions() }
    Scrolling {
        item { Item(stringResource(R.string.captions), captionValue(captions), detail = note) { k.tapCaptions() } }
        item {
            val controlCenter = stringResource(R.string.control_center)
            Item(controlCenter) { home(); remote.press(Companion.Button.Home, holdMs = 1000, label = controlCenter) }
        }
        item { Item(stringResource(R.string.power), powerValue(power)) { go(Page.Power) } }
        item { Item(stringResource(R.string.settings)) { go(Page.Settings) } }
    }
}

/** The Apple TV's sleep state, with Sleep and Wake both always offered. */
@Composable
private fun PowerPage(remote: Remote, power: Power, home: () -> Unit) {
    val k = remote.controller
    Scrolling {
        item { Item(stringResource(R.string.apple_tv), powerValue(power)) }
        item { Item(stringResource(R.string.sleep)) { home(); k.setPower(false) } }
        item { Item(stringResource(R.string.wake)) { home(); k.setPower(true) } }
        item { Item(stringResource(R.string.check)) { k.checkPower() } }
    }
}

@Composable
private fun SettingsPage(remote: Remote, tv: Tv, go: (Page) -> Unit) {
    val hints by remote.hints.collectAsState()
    val touchpad by remote.touchpad.collectAsState()
    val vibration by remote.vibration.collectAsState()
    Scrolling {
        item { Item(stringResource(R.string.hints), stringResource(if (hints) R.string.hints_on else R.string.hints_off)) { remote.setHints(!hints) } }
        item { Item(stringResource(R.string.touchpad), stringResource(touchpad.label)) { go(Page.Touchpad) } }
        item { Item(stringResource(R.string.vibration), stringResource(if (vibration) R.string.vibration_on else R.string.vibration_off)) { remote.setVibration(!vibration) } }
        item { Item(stringResource(R.string.apple_tv), tv.name) { go(Page.Device) } }
        item { Item(stringResource(R.string.advanced)) { go(Page.Advanced) } }
        item { Item(stringResource(R.string.help)) { go(Page.Help) } }
        item { Item(stringResource(R.string.about)) { go(Page.About) } }
    }
}

@Composable
private fun DevicePage(remote: Remote, tv: Tv, go: (Page) -> Unit) {
    Scrolling {
        item { Item(stringResource(R.string.name), tv.name) }
        if (tv.model.isNotEmpty()) item { Item(stringResource(R.string.model), tv.model) }
        item { Item(stringResource(R.string.address), tv.host) }
        item { Item(stringResource(R.string.choose_another)) { remote.disconnect() } }
        item { Item(stringResource(R.string.forget_pairing)) { go(Page.Forget) } }
    }
}

/** The one confirmation: forgetting means typing the TV's code again. */
@Composable
private fun ForgetPage(remote: Remote, tv: Tv, cancel: () -> Unit) {
    Note(stringResource(R.string.forget_question, tv.name))
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButtonMMD(onClick = cancel, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { TextMMD(stringResource(R.string.cancel)) }
        OutlinedButtonMMD(onClick = { remote.forget(tv) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { TextMMD(stringResource(R.string.forget)) }
    }
}

/** Client compatibility and what the remote currently knows (read-only). */
@Composable
private fun AdvancedPage(remote: Remote, go: (Page) -> Unit) {
    val k = remote.controller
    val version by remote.clientVersion.collectAsState()
    val link by k.link.collectAsState()
    val media by k.media.collectAsState()
    val current by k.current.collectAsState()
    val captions by k.captions.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
    val newer = version == Companion.CLIENT_VERSION_IOS18
    Scrolling {
        item {
            Item(stringResource(R.string.client), stringResource(if (newer) R.string.client_ios18 else R.string.client_standard), detail = version) {
                remote.setClientVersion(if (newer) Companion.CLIENT_VERSION_PYATV else Companion.CLIENT_VERSION_IOS18)
            }
        }
        // Read-only: what the remote currently knows. The heading stays with its first row, so a page never ends on it.
        item {
            Column {
                TextMMD(stringResource(R.string.diagnostics), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp).semantics { heading() })
                Item(stringResource(R.string.connection), stringResource(when (link) {
                    Link.Connected -> R.string.connected; Link.Connecting -> R.string.connecting; Link.Idle -> R.string.offline; is Link.Failed -> R.string.failed
                }), plain = true)
            }
        }
        item { Item(stringResource(R.string.media_flags), media?.let { "0x%04X".format(it.flags) } ?: stringResource(R.string.none), plain = true) }
        item { Item(stringResource(R.string.player), stringResource(if (current?.player != null) R.string.reported else R.string.none), plain = true) }
        item { Item(stringResource(R.string.playback_rate), current?.rate?.let { "%.1f".format(it) } ?: stringResource(R.string.none), plain = true) }
        item { Item(stringResource(R.string.playback_state), current?.state?.toString() ?: stringResource(R.string.none), plain = true) }
        item {
            Item(stringResource(R.string.captions_offered), stringResource(when (current?.captionOptions) {
                true -> R.string.yes; false -> R.string.no; null -> R.string.not_said
            }), plain = true)
        }
        item { Item(stringResource(R.string.captions), captionValue(captions), plain = true) }
        item {
            Item(stringResource(R.string.last_update), current?.let { stringResource(R.string.seconds_ago, ((System.currentTimeMillis() - it.receivedAt) / 1000).toInt()) }
                ?: stringResource(R.string.none), plain = true)
        }
        item {
            Column {
                androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp))
                Item(stringResource(R.string.app_version), app, plain = true)
            }
        }
        item { Item(stringResource(R.string.debug_log)) { go(Page.Log) } }
    }
}

/** The latest debug log lines, newest first; the full log is also in a file adb can pull. */
@Composable
private fun LogPage() {
    var lines by remember { mutableStateOf(DebugLog.recent(200).reversed()) }
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButtonMMD(onClick = { lines = DebugLog.recent(200).reversed() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { TextMMD(stringResource(R.string.refresh)) }
        OutlinedButtonMMD(onClick = { DebugLog.clear(); lines = emptyList() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { TextMMD(stringResource(R.string.clear)) }
    }
    Scrolling {
        if (lines.isEmpty()) item { Note(stringResource(R.string.empty)) }
        lines.forEachIndexed { i, l -> item("$i:$l") { TextMMD(l, style = MaterialTheme.typography.labelSmall, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) } }
    }
}

/** How the touch surface moves the Apple TV's focus: each choice on its own row, as in Mudita's Settings. */
@Composable
private fun TouchpadPage(remote: Remote) {
    val touchpad by remote.touchpad.collectAsState()
    Scrolling {
        item { Choice(stringResource(R.string.tp_swipe), stringResource(R.string.tp_swipe_detail), touchpad == Touchpad.Swipe) { remote.setTouchpad(Touchpad.Swipe) } }
        item { Choice(stringResource(R.string.tp_arrows), stringResource(R.string.tp_arrows_detail), touchpad == Touchpad.Arrows) { remote.setTouchpad(Touchpad.Arrows) } }
        item { Choice(stringResource(R.string.tp_both), stringResource(R.string.tp_both_detail), touchpad == Touchpad.Both) { remote.setTouchpad(Touchpad.Both) } }
    }
}

/** One choice, like Mudita's language list: the circle, then the label where the dotted line starts. */
@Composable
private fun Choice(label: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val state = stringResource(if (selected) R.string.selected else R.string.not_selected)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.RadioButton, onClick = onClick)
        .semantics(mergeDescendants = true) { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(64.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterStart) {
            com.mudita.mmd.components.radio_button.RadioButtonMMD(selected = selected, onClick = onClick)
        }
        Column(Modifier.padding(vertical = 8.dp)) {
            TextMMD(label, style = MaterialTheme.typography.titleMedium)
            TextMMD(detail, style = MaterialTheme.typography.labelMedium)
        }
    }
    Dotted(Modifier.padding(start = 64.dp, end = 20.dp))
}

@Composable
private fun HelpPage() {
    Scrolling {
        item { Item(stringResource(R.string.help_swipe), stringResource(R.string.help_move)) }
        item { Item(stringResource(R.string.help_tap), stringResource(R.string.btn_select)) }
        item { Item(stringResource(R.string.help_hold), stringResource(R.string.help_options)) }
        item { Item(stringResource(R.string.help_hold_tv), stringResource(R.string.control_center)) }
        item { Item(stringResource(R.string.help_side_buttons), stringResource(R.string.help_volume)) }
        item { Item(stringResource(R.string.help_arrows_touchpad), stringResource(R.string.help_tap_edge)) }
        item { Item(stringResource(R.string.tp_both), stringResource(R.string.tp_both_detail)) }
        item { Item(stringResource(R.string.help_cc_off), stringResource(R.string.help_foreign_parts)) }
    }
}


/**
 * Typing into the Apple TV's search (or any) field, with the phone's own
 * keyboard (and its voice typing, if it has one). It opens by itself when the
 * Apple TV opens a field ([fieldId]), or from the Keyboard button. It belongs
 * to that one field: if the Apple TV moves to another field, nothing more is
 * typed until "Use this field".
 */
@Composable
private fun KeyboardScreen(remote: Remote, fieldId: String?, onDone: () -> Unit) {
    val k = remote.controller
    val keyboard by k.keyboard.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var boundId by remember { mutableStateOf(fieldId ?: (keyboard as? Keyboard.Field)?.id) }
    var text by remember { mutableStateOf(boundId?.let { k.textFor(it) } ?: "") }
    var message by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { sending?.cancel(); keys?.hide() } }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (boundId == null) k.refreshKeyboard() }
    androidx.compose.runtime.LaunchedEffect(keyboard) {
        val f = keyboard
        if (boundId == null && f is Keyboard.Field) { boundId = f.id; text = k.textFor(f.id) }
    }
    val box = stringResource(R.string.kb_box)
    val field = keyboard as? Keyboard.Field
    val usable = field != null && field.id == boundId
    // The phone's keyboard comes up once, when the sheet opens for a field (not again on every change).
    androidx.compose.runtime.LaunchedEffect(usable) {
        if (usable) { kotlinx.coroutines.delay(150); runCatching { focus.requestFocus() }; keys?.show() }
    }
    when {
        keyboard is Keyboard.Unavailable -> Note(stringResource(R.string.offline))
        field == null -> Note(stringResource(R.string.kb_no_field))
        !usable -> Note(stringResource(R.string.kb_other_field))
    }
    TextFieldMMD(
        value = text,
        onValueChange = { v ->
            text = v
            val id = boundId ?: return@TextFieldMMD
            sending?.cancel()
            // A short pause before sending, so a word goes as one change (and composing text settles).
            sending = scope.launch {
                kotlinx.coroutines.delay(350)
                message = when (k.setText(id, v)) {
                    TextResult.Sent -> ""
                    TextResult.FieldChanged -> Words.of(R.string.kb_not_sent_field)
                    TextResult.NoField -> Words.of(R.string.kb_not_sent_no_field)
                    TextResult.NotSent -> Words.of(R.string.kb_not_sent_offline)
                    TextResult.Uncertain -> Words.of(R.string.kb_dropped)
                }
            }
        },
        enabled = usable,
        singleLine = true,
        placeholder = { TextMMD(stringResource(R.string.kb_placeholder)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus)
            .semantics { contentDescription = box },
    )
    if (message.isNotEmpty()) Note(message)
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButtonMMD(onClick = { runCatching { focus.requestFocus() }; keys?.show() }, enabled = usable,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { TextMMD(stringResource(R.string.show_keyboard)) }
        if (field != null && !usable) {
            OutlinedButtonMMD(onClick = { boundId = field.id; text = k.textFor(field.id); message = "" },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { TextMMD(stringResource(R.string.use_this_field)) }
        }
    }
    OutlinedButtonMMD(onClick = { sending?.cancel(); keys?.hide(); onDone() },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 56.dp)) { TextMMD(stringResource(R.string.done)) }
}

/**
 * A press that's a tap if let go quickly, or a hold (down until the finger
 * lifts) if [startHold] is given and the finger stays. An interrupted gesture
 * (scrolling away, the screen changing, the app leaving) still lets go.
 */
private fun Modifier.tapOrHold(
    onTap: () -> Unit, startHold: (() -> Controller.Hold)?, pressed: (Boolean) -> Unit = {}, held: () -> Unit = {},
): Modifier = pointerInput(startHold != null) {
    awaitEachGesture {
        awaitFirstDown()
        pressed(true)
        var hold: Controller.Hold? = null
        try {
            if (startHold == null) { if (waitForUpOrCancellation() != null) onTap(); return@awaitEachGesture }
            var finished = false
            val up = withTimeoutOrNull(HOLD_MS) { waitForUpOrCancellation().also { finished = true } }
            if (finished) { if (up != null) onTap(); return@awaitEachGesture }
            hold = startHold()
            held()
            waitForUpOrCancellation()
            hold.release()
        } finally {
            hold?.release(cancelled = true) // no effect if already let go
            pressed(false)
        }
    }
}

/**
 * A button's pressed look: it turns solid black (a single redraw, not an
 * animation) while the finger is down, and stays so for [PRESSED_MS] at
 * least so even a quick tap shows on E Ink.
 */
@Composable
private fun pressedState(): Pair<Boolean, (Boolean) -> Unit> {
    var down by remember { mutableStateOf(false) }
    var since by remember { mutableStateOf(0L) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return down to { now: Boolean ->
        if (now) { down = true; since = System.currentTimeMillis() }
        else scope.launch { kotlinx.coroutines.delay((PRESSED_MS - (System.currentTimeMillis() - since)).coerceAtLeast(0)); down = false }
    }
}

@Composable
private fun RemoteButton(
    glyph: Glyph, label: String, modifier: Modifier, enabled: Boolean = true, round: Boolean = false, filled: Boolean = false,
    holdLabel: String? = null, onHold: (() -> Controller.Hold)? = null, onClick: () -> Unit,
) {
    val shape = if (round) CircleShape else RoundedCornerShape(14.dp)
    val (down, setDown) = pressedState()
    val view = androidx.compose.ui.platform.LocalView.current
    val vibrate by LocalRemote.current.vibration.collectAsState()
    Box(modifier.heightIn(min = 64.dp).border(2.dp, Color.Black.copy(alpha = if (enabled) 1f else PALE), shape)
        // Pressed, a button inverts: outlined ones go black, the filled one goes white.
        .background(if (down != filled) Color.Black else Color.Transparent, shape)
        .then(if (enabled) Modifier.tapOrHold(onClick, onHold,
            pressed = { setDown(it); if (it) view.buzz(vibrate, android.view.HapticFeedbackConstants.VIRTUAL_KEY) },
            held = { view.buzz(vibrate, android.view.HapticFeedbackConstants.LONG_PRESS) }) else Modifier)
        .semantics {
            role = Role.Button
            contentDescription = label
            if (enabled) {
                onClick(label) { onClick(); true }
                // For screen readers, a long press is a one-second hold.
                if (holdLabel != null && onHold != null) onLongClick(holdLabel) { onHold().release(); true }
            } else disabled()
        },
        contentAlignment = Alignment.Center) {
        Box(Modifier.alpha(if (enabled) 1f else PALE)) { GlyphIcon(glyph, 32.dp, if (down != filled) Color.White else Color.Black) }
    }
}

/**
 * The touch surface. Swipe (the default): a step for each short stretch of a
 * swipe. Arrows: tap an edge to move a step. Both: arrows shown, and swiping
 * works too. Anywhere else, tap to select and hold still to hold select (an
 * app's options, say). Screen readers get the four directions, select and
 * hold as actions. −10, Info, Captions and +10 sit along its bottom, always.
 */
@Composable
private fun TouchSurface(remote: Remote, modifier: Modifier, openKeyboard: () -> Unit) {
    val k = remote.controller
    val touchpad by remote.touchpad.collectAsState()
    val hints by remote.hints.collectAsState()
    val vibrate by remote.vibration.collectAsState()
    val view = androidx.compose.ui.platform.LocalView.current
    val shape = RoundedCornerShape(14.dp)
    val surface = stringResource(R.string.touch_surface)
    val select = stringResource(R.string.btn_select)
    val holdSelect = stringResource(R.string.hold_select)
    val up = stringResource(R.string.btn_up)
    val down = stringResource(R.string.btn_down)
    val left = stringResource(R.string.btn_left)
    val right = stringResource(R.string.btn_right)
    // Which of −10, Keyboard, CC and +10 can be used now. CC is offered unless the app playing says outright that it
    // has no captions; skipping, unless the Apple TV says it isn't possible now (the home screen, say).
    val current by k.current.collectAsState()
    val media by k.media.collectAsState()
    val keys = listOf(media?.skipBackward != false, true, current?.captionOptions != false, media?.skipForward != false)
    // Children are clipped to the rounded outline (a pressed −10 or +10 follows the corner), and the outline is
    // drawn over them, so it stays whole.
    Column(modifier.clip(shape).border(2.dp, Color.Black, shape)) {
    Box(
        Modifier.weight(1f).fillMaxWidth()
            .semantics {
                contentDescription = surface
                onClick(select) { remote.press(Companion.Button.Select); true }
                onLongClick(holdSelect) { k.hold(Companion.Button.Select).release(); true }
                customActions = listOf(
                    CustomAccessibilityAction(up) { remote.press(Companion.Button.Up); true },
                    CustomAccessibilityAction(down) { remote.press(Companion.Button.Down); true },
                    CustomAccessibilityAction(left) { remote.press(Companion.Button.Left); true },
                    CustomAccessibilityAction(right) { remote.press(Companion.Button.Right); true },
                )
            }
            .pointerInput(touchpad, vibrate) {
                val step = 70.dp.toPx()
                fun edgeArrow(p: androidx.compose.ui.geometry.Offset): Companion.Button? {
                    if (!touchpad.showsArrows) return null
                    val edge = minOf(size.width, size.height) * 0.22f
                    return when {
                        p.y < edge -> Companion.Button.Up
                        p.y > size.height - edge -> Companion.Button.Down
                        p.x < edge -> Companion.Button.Left
                        p.x > size.width - edge -> Companion.Button.Right
                        else -> null
                    }
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val slop = viewConfiguration.touchSlop
                    var dx = 0f
                    var dy = 0f
                    var moved = false
                    var released = false
                    var finished = false
                    var hold: Controller.Hold? = null
                    try {
                        // First: a tap, the start of a swipe, or (if the finger stays still) a hold.
                        withTimeoutOrNull(HOLD_MS) {
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                if (c == null) { finished = true; return@withTimeoutOrNull }
                                if (!c.pressed) { released = true; finished = true; return@withTimeoutOrNull }
                                val d = c.positionChange()
                                dx += d.x; dy += d.y
                                c.consume()
                                if (abs(dx) > slop || abs(dy) > slop) { moved = true; finished = true; return@withTimeoutOrNull }
                            }
                        }
                        val arrow = edgeArrow(down.position)
                        if (released) {
                            view.buzz(vibrate, android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                            remote.press(arrow ?: Companion.Button.Select)
                            return@awaitEachGesture
                        }
                        if (!finished) {
                            // Held still: select is held down until the finger lifts (an edge arrow just waits for it).
                            if (arrow == null) { hold = k.hold(Companion.Button.Select); view.buzz(vibrate, android.view.HapticFeedbackConstants.LONG_PRESS) }
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                c.consume()
                                if (!c.pressed) break
                            }
                            hold?.release() ?: arrow?.let { remote.press(it) }
                            return@awaitEachGesture
                        }
                        // A swipe: a step each stretch along one axis (Arrows alone doesn't swipe).
                        while (moved) {
                            if (touchpad.swipes && (abs(dx) >= step || abs(dy) >= step)) {
                                remote.press(if (abs(dx) > abs(dy)) (if (dx > 0) Companion.Button.Right else Companion.Button.Left)
                                             else (if (dy > 0) Companion.Button.Down else Companion.Button.Up))
                                dx = 0f; dy = 0f
                            }
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val d = c.positionChange()
                            dx += d.x; dy += d.y
                            c.consume()
                        }
                    } finally {
                        hold?.release(cancelled = true) // no effect if already let go
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (touchpad.showsArrows) {
            Arrow("▲", Modifier.align(Alignment.TopCenter).padding(top = 14.dp))
            Arrow("▼", Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
            Arrow("◀", Modifier.align(Alignment.CenterStart).padding(start = 16.dp))
            Arrow("▶", Modifier.align(Alignment.CenterEnd).padding(end = 16.dp))
        }
        if (hints) TextMMD(stringResource(when (touchpad) { Touchpad.Swipe -> R.string.hint_swipe; Touchpad.Arrows -> R.string.hint_arrows; Touchpad.Both -> R.string.hint_both }),
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.Black))
    PlaybackStrip(remote, keys, openKeyboard)
    }
}

/** The strip's height. */
private val StripHeight = 60.dp

/** −10, Keyboard, Captions, +10, along the bottom of the touch surface; [keys] says which can be used now. */
@Composable
private fun PlaybackStrip(remote: Remote, keys: List<Boolean>, openKeyboard: () -> Unit) {
    val k = remote.controller
    val captions by k.captions.collectAsState()
    val (canBack, _, usable, canAhead) = keys
    // The last setting read stays shown while it's being read again (no flicker on E Ink).
    val lastMode = remember { arrayOfNulls<Int>(1) }
    (captions as? Captions.Mode)?.let { lastMode[0] = it.code }
    if (captions == Captions.Disconnected) lastMode[0] = null
    val ccValue = lastMode[0]?.let { captionName(it) }
    Row(Modifier.fillMaxWidth().height(StripHeight)) {
        StripButton(stringResource(R.string.back_10), Modifier.weight(1f), enabled = canBack, onClick = { remote.skip(-10.0) }) { ink -> GlyphIcon(Glyph.SkipBack, 30.dp, ink) }
        StripButton(stringResource(R.string.keyboard), Modifier.weight(1f), onClick = openKeyboard) { ink -> GlyphIcon(Glyph.Keyboard, 30.dp, ink) }
        StripButton(if (usable) stringResource(R.string.captions_state, if (captions == Captions.Switching) stringResource(R.string.switching) else ccValue ?: stringResource(R.string.unknown))
            else stringResource(R.string.no_captions),
            Modifier.weight(1f), enabled = usable, onClick = { k.tapCaptions() }) { ink ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GlyphIcon(Glyph.Captions, 30.dp, ink)
                val label = if (captions == Captions.Switching) "…" else ccValue
                if (usable && label != null) TextMMD(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = ink)
            }
        }
        StripButton(stringResource(R.string.ahead_10), Modifier.weight(1f), enabled = canAhead, onClick = { remote.skip(10.0) }) { ink -> GlyphIcon(Glyph.SkipForward, 30.dp, ink) }
    }
}

/**
 * A strip button: solid black while pressed (as the other buttons); pale and inert when [enabled] is false. the author
 * tried dotted outlines here, round the icon, on the frame and inset, and chose the fade (Dec 2: "the faded looks WAY
 * better").
 */
@Composable
private fun StripButton(label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit, content: @Composable (Color) -> Unit) {
    val (down, setDown) = pressedState()
    val view = androidx.compose.ui.platform.LocalView.current
    val vibrate by LocalRemote.current.vibration.collectAsState()
    Box(modifier.fillMaxHeight().background(if (down) Color.Black else Color.Transparent)
        .then(if (enabled) Modifier.tapOrHold(onClick, null, pressed = {
            setDown(it); if (it) view.buzz(vibrate, android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        }) else Modifier)
        .semantics {
            role = Role.Button
            contentDescription = label
            if (enabled) onClick(label) { onClick(); true } else disabled()
        },
        contentAlignment = Alignment.Center) {
        Box(Modifier.alpha(if (enabled) 1f else PALE)) { content(if (down) Color.White else Color.Black) }
    }
}

@Composable
private fun Arrow(glyph: String, modifier: Modifier) {
    TextMMD(glyph, style = MaterialTheme.typography.titleLarge, modifier = modifier)
}
