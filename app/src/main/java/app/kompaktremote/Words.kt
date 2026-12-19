package app.kompaktremote

import android.content.Context
import androidx.annotation.StringRes

/**
 * The app's words in the phone's language, for code with no screen to ask (the connection, pairing, the Apple TV's
 * answers). The screens ask with stringResource. The words themselves are in res/values-<code>/strings.xml, written
 * by scripts/words.py.
 */
object Words {
    @Volatile private var source: ((Int, Array<out Any>) -> String)? = null

    /** Called once as the app starts. */
    fun use(context: Context) {
        val app = context.applicationContext
        source = { id, args -> app.getString(id, *args) }
    }

    /** For tests, which have no Android to ask. */
    internal fun use(words: (Int, Array<out Any>) -> String) { source = words }

    fun of(@StringRes id: Int, vararg args: Any): String =
        (source ?: error("Words.use wasn't called")).invoke(id, args)
}
