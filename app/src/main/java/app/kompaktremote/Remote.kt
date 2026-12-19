package app.kompaktremote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** An Apple TV found on the Wi-Fi; [networkId] is its permanent "rpMRtID" (tvOS 16+), when announced. */
data class Tv(val name: String, val host: String, val port: Int, val model: String, val networkId: String? = null)

/**
 * The app's state: Apple TVs found on the network (Bonjour,
 * `_companion-link._tcp`), the pairings made, and the connection to the TV
 * in use (through [Controller], which reconnects when needed).
 */
class Remote(private val context: Context) {
    init {
        Words.use(context)
        DebugLog.file = runCatching { java.io.File(context.getExternalFilesDir(null), "kompaktremote-log.txt") }.getOrNull()
    }
    private val prefs = context.getSharedPreferences("remote", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val tvs = MutableStateFlow<List<Tv>>(emptyList())
    val status = MutableStateFlow("")
    val current = MutableStateFlow<Tv?>(null)
    /** The TV waiting for its PIN while pairing. */
    val pairing = MutableStateFlow<Tv?>(null)
    private var connection: Companion? = null

    /**
     * This phone's key for the Apple TVs. It's kept sealed (security check-up 2026-11-12, SEC-1): one saved plain before
     * is sealed here once the sealed copy reads back the same. A key that can't be opened (the phone's keystore was
     * reset) means pairing again, never a crash.
     */
    val identity: Identity by lazy {
        val id = prefs.getString("pairingId", null) ?: UUID.randomUUID().toString().uppercase().also { prefs.edit().putString("pairingId", it).apply() }
        val stored = prefs.getString("seed", null)
        Sealed.migrate(stored)?.let { prefs.edit().putString("seed", it).apply() }
        val seed = stored?.let { runCatching { Base64.decode(Sealed.open(it), Base64.NO_WRAP) }.getOrNull() }?.takeIf { it.size == 32 }
            ?: ByteArray(32).also { Crypto.random.nextBytes(it); prefs.edit().putString("seed", Sealed.seal(Base64.encodeToString(it, Base64.NO_WRAP))).apply() }
        Identity(id, seed)
    }

    /** The pairings, filed by each Apple TV's own identity (see [PairingBook]). */
    private val book = PairingBook(object : KeyValues {
        override fun get(key: String) = runCatching { prefs.getString(key, null) }.getOrNull()
        override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
        override fun remove(key: String) { prefs.edit().remove(key).apply() }
        override fun keys(): Set<String> = prefs.all.keys
    })
    /** Apple TVs found to share a paired one's name without being it (in this run of the app). */
    private val notOurs = mutableSetOf<String>()
    private fun Tv.spot() = "$name@$host"
    /** The pairing used for the current connection. */
    private var inUse: SavedPairing? = null

    fun isPaired(tv: Tv) = tv.spot() !in notOurs && book.candidates(tv).isNotEmpty()

    /** The Apple TVs paired with, by name, whether or not they're on this Wi-Fi. */
    fun pairedNames(): List<String> = book.all().map { it.name }.distinct().sorted()

    // region Finding Apple TVs

    private val nsd = context.getSystemService(NsdManager::class.java)
    private var listener: NsdManager.DiscoveryListener? = null

    fun startDiscovery() {
        if (listener != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { listener = null }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) { tvs.value = tvs.value.filter { it.name != info.serviceName } }
            override fun onServiceFound(info: NsdServiceInfo) = resolve(info)
        }
        listener = l
        nsd.discoverServices("_companion-link._tcp", NsdManager.PROTOCOL_DNS_SD, l)
    }

    fun stopDiscovery() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
    }

    @Suppress("DEPRECATION")
    private fun resolve(info: NsdServiceInfo) {
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                // One resolve at a time on older Android: try again shortly.
                if (code == NsdManager.FAILURE_ALREADY_ACTIVE) scope.launch { kotlinx.coroutines.delay(400); resolve(info) }
            }
            override fun onServiceResolved(info: NsdServiceInfo) {
                val model = info.attributes["rpMd"]?.let { String(it) } ?: ""
                // HomePods, Macs and iPhones advertise the same service; only Apple TVs take remote commands.
                // Macs send no model at all, so a missing model doesn't count as an Apple TV either.
                if (!isAppleTv(model)) return
                val host = info.host?.hostAddress ?: return
                val networkId = (info.attributes["rpMRtID"] ?: info.attributes["rpmrtid"])?.let { String(it) }?.takeIf { it.isNotBlank() }
                DebugLog.add("found ${info.serviceName} $host:${info.port} model=$model id=${networkId ?: "-"}")
                val tv = Tv(info.serviceName, host, info.port, model, networkId)
                scope.launch {
                    tvs.value = (tvs.value.filter { it.name != tv.name } + tv).sortedBy { it.name }
                    autoPick()
                }
            }
        })
    }

    // endregion

    // region Pairing and connecting

    /** Connects by itself when a paired Apple TV turns up, until the user picks from the list by hand. */
    private var autoConnect = true
    private var autoJob: kotlinx.coroutines.Job? = null

    /**
     * Connects to a paired Apple TV on this Wi‑Fi: the one used last if it's
     * here, otherwise (after a moment, in case the last one is still being
     * found) the first paired one found.
     */
    private fun autoPick() {
        if (!autoConnect || current.value != null || pairing.value != null) return
        val here = tvs.value.filter { isPaired(it) }
        if (here.isEmpty()) return
        here.firstOrNull { tv -> book.candidates(tv).any { book.isLast(it) } }?.let { autoJob?.cancel(); use(it); return }
        if (autoJob?.isActive == true) return
        autoJob = scope.launch {
            kotlinx.coroutines.delay(1500)
            if (autoConnect && current.value == null && pairing.value == null) tvs.value.firstOrNull { isPaired(it) }?.let { use(it) }
        }
    }

    /** Asks the Apple TV to show a PIN. */
    fun startPairing(tv: Tv) {
        scope.launch {
            status.value = Words.of(R.string.asking_code, tv.name)
            val c = Companion(tv.host, tv.port, identity)
            runCatching { c.startPairing() }
                .onSuccess { connection = c; pairing.value = tv; status.value = "" }
                .onFailure { android.util.Log.e("TVRemote", "start pairing failed", it); status.value = Words.of(R.string.pairing_start_failed, it.message ?: it.javaClass.simpleName) }
        }
    }

    fun finishPairing(pin: String) {
        val tv = pairing.value ?: return
        val c = connection ?: return
        scope.launch {
            status.value = Words.of(R.string.pairing_progress)
            runCatching { c.finishPairing(pin.trim(), "Kompakt") }
                .onSuccess {
                    book.add(tv, it) // filed by this Apple TV's own identity: any other "Living Room" stays paired
                    notOurs -= tv.spot()
                    pairing.value = null
                    use(tv)
                }
                .onFailure { android.util.Log.e("TVRemote", "pairing failed", it); status.value = Words.of(R.string.pairing_failed, it.message ?: it.javaClass.simpleName) }
        }
    }

    fun cancelPairing() {
        connection?.close(); connection = null
        pairing.value = null
        status.value = ""
    }

    /** Connects to a paired Apple TV and makes it the one the buttons control. */
    fun use(tv: Tv) {
        if (!isPaired(tv)) return startPairing(tv)
        autoJob?.cancel()
        if (current.value != tv) controller.stop()
        current.value = tv
        prefs.edit().putString("last", tv.name).apply() // still kept, for older versions
        controller.start()
    }

    /**
     * One connection attempt to the current TV, proving it's the one paired
     * with: each pairing that could be it is tried in turn. If none is, it's a
     * different Apple TV with the same name: back to the list, where it can be
     * paired (the others stay paired).
     */
    private suspend fun open(): Companion {
        val tv = current.value ?: throw java.io.IOException("No Apple TV chosen")
        val (saved, c) = try {
            connectFirst(tv, book.candidates(tv)) { s ->
                Companion(tv.host, tv.port, identity, clientVersion = clientVersion.value).also { it.connect(StoredPairing(s.tvId, s.publicKey)) }
            }
        } catch (e: DifferentAppleTv) {
            notOurs += tv.spot()
            scope.launch { disconnect(); status.value = e.message ?: "" }
            throw e
        }
        book.connected(saved, tv, c.verifiedTvId)
        inUse = saved
        return c
    }

    val controller = Controller(scope, ::open, staleStore = object : StaleStore {
        // Kept in order, newest last, one per line (a string set wouldn't keep the order).
        override fun load() = prefs.getString("staleSnapshots", null)?.split("\n")?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        override fun save(signatures: Set<String>) { prefs.edit().putString("staleSnapshots", signatures.joinToString("\n")).apply() }
    })

    /** Tries again after a failure (the status line is tappable). */
    fun retry() = controller.start()

    /** Back to the list (and no connecting by itself until the app is next opened). */
    fun disconnect() {
        autoConnect = false
        autoJob?.cancel()
        controller.stop()
        current.value = null
        inUse = null
        status.value = ""
    }

    /** Forgets this Apple TV only; another with the same name stays paired. */
    fun forget(tv: Tv) {
        (inUse?.takeIf { current.value == tv } ?: book.candidates(tv).firstOrNull())?.let { book.remove(it) }
        if (current.value == tv) disconnect()
    }

    /** The app went to the back: let go of any held button and the connection (and its battery use). */
    fun pause() {
        controller.foreground.value = false
        controller.stop()
    }

    /** The app came back: reconnect to the TV in use. */
    fun resume() {
        controller.foreground.value = true
        if (current.value != null) controller.start() else { autoConnect = true; autoPick() }
    }

    /** How the touch surface works. Before 0.6 there was only "arrows" on or off; arrows stay arrows, the rest becomes Touch. */
    val touchpad = MutableStateFlow(Touchpad.from(prefs.getString("touchpad", null), prefs.getBoolean("arrows", false)))
    fun setTouchpad(t: Touchpad) { touchpad.value = t; prefs.edit().putString("touchpad", t.key).apply() }
    fun setArrows(on: Boolean) = setTouchpad(if (on) Touchpad.Arrows else Touchpad.Swipe)

    /** A short vibration on presses, and a longer one when a hold starts. */
    val vibration = MutableStateFlow(prefs.getBoolean("vibration", false))
    fun setVibration(on: Boolean) { vibration.value = on; prefs.edit().putBoolean("vibration", on).apply() }

    /** The client version announced to the Apple TV (pyatv's, unless the newer one is chosen in More). */
    val clientVersion = MutableStateFlow(prefs.getString("clientVersion", null) ?: Companion.CLIENT_VERSION_PYATV)
    fun setClientVersion(v: String) {
        clientVersion.value = v
        prefs.edit().putString("clientVersion", v).apply()
        controller.stop()
        controller.start()
    }

    /** Short hints on the touch surface. */
    val hints = MutableStateFlow(prefs.getBoolean("hints", true))
    fun setHints(on: Boolean) { hints.value = on; prefs.edit().putBoolean("hints", on).apply() }


    fun close() {
        controller.stop()
        stopDiscovery()
        scope.cancel()
    }

    fun press(button: Companion.Button, holdMs: Long = 0, label: String = Words.of(button.label)) = controller.press(button, holdMs, label)
    fun skip(seconds: Double) = controller.skip(seconds)

    // endregion
}

/**
 * The touch surface: Swipe moves one step per stretch (best on E Ink); Arrows
 * taps an edge; Both shows the arrows and swipes too. (0.6's Touch mode drifted
 * on the Kompakt and is gone: it reads as Swipe.)
 */
enum class Touchpad(val key: String, @androidx.annotation.StringRes val label: Int) {
    Swipe("swipe", R.string.tp_swipe), Arrows("arrows", R.string.tp_arrows), Both("both", R.string.tp_both);
    val showsArrows get() = this != Swipe
    val swipes get() = this != Arrows
    companion object {
        fun from(key: String?, oldArrows: Boolean) = values().firstOrNull { it.key == key } ?: if (oldArrows) Arrows else Swipe
    }
}

/** Whether a Companion service's model ("rpMd") is an Apple TV, e.g. "AppleTV11,1"; Macs send none. */
internal fun isAppleTv(model: String?) = model?.startsWith("AppleTV") == true
