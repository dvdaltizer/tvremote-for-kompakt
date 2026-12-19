package app.kompaktremote

import java.io.File

/**
 * The app's English words for tests on the Mac, which have no Android to ask: read from res/values/strings.xml (as
 * scripts/words.py writes it) and looked up by R.string's ids. Each test class that reaches the app's words calls
 * [install] first.
 */
object EnglishWords {
    private val words: Map<Int, String> by lazy {
        val xml = File("src/main/res/values/strings.xml").readText()
        val byName = Regex("""<string name="(\w+)"[^>]*>(.*?)</string>""").findAll(xml).associate { m ->
            m.groupValues[1] to m.groupValues[2].replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        }
        R.string::class.java.fields.associate { f -> f.getInt(null) to (byName[f.name] ?: error("no English for ${f.name}")) }
    }

    fun install() = Words.use { id, args -> String.format(java.util.Locale.US, words.getValue(id), *args) }
}
