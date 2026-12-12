package xyz.amasuda.ws

/**
 * The user scripts shipped with the app (`assets/userscripts`), such as the Vim keys. They are installed and
 * turned on the first time the app starts, follow the app's copy on every update, and can be turned off or
 * reset but not deleted.
 *
 * A script the user installed over a built-in one (same `@name` and `@namespace`) is theirs: it is left alone
 * until they reset it.
 */
class BuiltinScripts(
    private val store: UserScriptStore,
    sources: List<String>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val bundled: Map<String, String> = sources.associateBy { UserScriptMeta.parse(it).id }

    /** Installs missing built-in scripts and brings changed ones up to the app's copy, keeping on / off and values. */
    fun sync() {
        bundled.forEach { (id, source) ->
            val installed = store.find(id)
            if (installed == null || (installed.builtin && installed.source != source)) install(source)
        }
    }

    /** Whether the app ships a script with this id, so it can be reset to the app's copy. */
    fun isBundled(id: String): Boolean = id in bundled

    /** Puts the app's copy back in place of whatever is installed under [id], keeping on / off and values. */
    fun reset(id: String) {
        bundled[id]?.let { install(it) }
    }

    private fun install(source: String) {
        val now = clock()
        store.install(UserScript(source, installedAt = now, updatedAt = now, builtin = true))
    }
}
