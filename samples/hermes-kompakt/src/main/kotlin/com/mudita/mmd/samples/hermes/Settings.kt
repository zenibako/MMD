package com.mudita.mmd.samples.hermes

import android.content.Context
import android.util.Log
import org.json.JSONArray
import java.io.File

/**
 * One Hermes profile on the server. [slug] "" is the default profile, served at the root
 * routes; any other slug is reached under `/p/<slug>/` (multiplexed gateway). Each profile
 * has its own `API_SERVER_KEY`.
 */
data class HermesProfile(
    val slug: String,
    val apiKey: String,
    /** A name the user chose in Settings; blank uses the name derived from Hermes. Display only. */
    val displayName: String = "",
) {
    val isDefault: Boolean get() = slug.isEmpty()
}

/**
 * Connection settings, in SharedPreferences. The profiles' API keys are stored encrypted with
 * an Android Keystore key (see KeyVault.kt); everything else is plain.
 */
data class HermesSettings(
    /** Hermes API server base URL, e.g. `https://hermes.my-tailnet.ts.net` (no trailing slash). */
    val baseUrl: String = "",
    /** Profiles to talk to; the first is always the default profile. */
    val profiles: List<HermesProfile> = listOf(HermesProfile("", "")),
    /** Slug of the profile the app is currently using. */
    val activeProfile: String = "",
) {
    val active: HermesProfile get() = profile(activeProfile)
    val isHermesConfigured: Boolean get() = baseUrl.isNotBlank() && active.apiKey.isNotBlank()

    /** The profile with [slug], or the default profile if there is none. */
    fun profile(slug: String): HermesProfile = profiles.firstOrNull { it.slug == slug } ?: profiles.first()
}

object SettingsStore {
    const val PREFS = "hermes_settings"

    /** The cipher for profile keys; tests never reach this (they use KeyVault's functions). */
    private val cipher: KeyCipher by lazy { AesGcmCipher(AndroidKeystoreKey::get) }

    private fun io(context: Context): SettingsIO {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return object : SettingsIO {
            override fun getString(key: String): String? = p.getString(key, null)

            override fun commit(puts: Map<String, String>, removes: Set<String>): Boolean {
                val edit = p.edit()
                puts.forEach { (k, v) -> edit.putString(k, v) }
                removes.forEach { edit.remove(it) }
                return edit.commit()
            }
        }
    }

    /** Whether this process has finished moving plaintext keys to encrypted ones. */
    @Volatile private var migrated = false

    /**
     * Encrypts any plaintext API keys left by older builds (safe to repeat; see
     * [migratePlaintextKeys]). Runs once per process, and again on later loads until it's done.
     */
    @Synchronized
    fun migrateKeys(context: Context) {
        if (migrated) return
        val result = runCatching { migratePlaintextKeys(io(context), cipher) }.getOrElse {
            Log.w("Hermes", "Key migration failed: ${it.javaClass.simpleName}")
            KeyMigration.INCOMPLETE
        }
        if (result == KeyMigration.DONE) Log.i("Hermes", "API keys moved to encrypted storage")
        migrated = result != KeyMigration.INCOMPLETE
    }

    fun load(context: Context): HermesSettings {
        migrateKeys(context)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val defaults = HermesSettings()
        return HermesSettings(
            baseUrl = p.getString("baseUrl", defaults.baseUrl).orEmpty(),
            profiles = openProfiles(io(context), cipher) { slug ->
                Log.w("Hermes", "Saved key for profile '${slug.ifEmpty { "default" }}' can't be opened; enter it again")
            },
            activeProfile = p.getString("activeProfile", "").orEmpty(),
        )
    }

    /**
     * Saves [s] with every API key encrypted; with [sync] the write is committed to disk and its
     * success returned. Nothing is written if the Keystore can't encrypt (false).
     */
    fun save(context: Context, s: HermesSettings, sync: Boolean = false): Boolean {
        val profiles = try {
            sealProfiles(s.profiles, cipher)
        } catch (e: Exception) {
            Log.w("Hermes", "Settings not saved: key encryption failed (${e.javaClass.simpleName})")
            return false
        }
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("baseUrl", normalizeUrl(s.baseUrl))
            .putString(PROFILES_PREF, profiles)
            .putString("activeProfile", s.profile(s.activeProfile).slug)
            // Notifications moved to the ntfy Kompakt app; drop this app's old ntfy settings.
            .remove("ntfyServer")
            .remove("ntfyTopic")
            .remove("ntfyToken")
            .remove("urgentPriority")
        if (sync) return edit.commit()
        edit.apply()
        return true
    }

    /** Name of the one-time import file in the app's external files dir. */
    const val IMPORT_FILE = "profiles-import.json"

    /**
     * Merges profiles from a one-time import file, then deletes the file. tools/import-profiles.py
     * pushes it over adb so long API keys never have to be typed on the phone. The format is
     * `[{"slug": "researcher", "apiKey": "…"}]`. The default profile is never touched, and a
     * slug that already exists gets the imported key. Returns how many profiles were merged.
     */
    fun importPendingProfiles(context: Context): Int {
        val file = File(context.getExternalFilesDir(null) ?: return 0, IMPORT_FILE)
        if (!file.exists()) return 0
        val incoming = try {
            JSONArray(file.readText()).objects()
                .map { HermesProfile(it.optString("slug").trim(), it.optString("apiKey").trim()) }
                .filter { isValidProfileSlug(it.slug) && it.apiKey.isNotBlank() }
                .distinctBy { it.slug }
        } catch (e: Exception) {
            // Unreadable, so a retry can't help; the file holds API keys, so don't leave it.
            Log.w("Hermes", "Profile import failed: ${e.javaClass.simpleName}")
            file.delete()
            return 0
        }
        if (incoming.isNotEmpty()) {
            val s = load(context)
            val kept = s.profiles.filterNot { p -> incoming.any { it.slug == p.slug } }
            // A re-import replaces the key but keeps a display name the user chose.
            val merged = incoming.map { inc ->
                inc.copy(displayName = s.profiles.firstOrNull { it.slug == inc.slug }?.displayName.orEmpty())
            }
            if (!save(context, s.copy(profiles = kept + merged), sync = true)) {
                // Keep the file so the next start retries the import.
                Log.w("Hermes", "Profile import not saved; will retry on next start")
                return 0
            }
        }
        Log.i("Hermes", "Imported ${incoming.size} profile(s): ${incoming.joinToString { it.slug }}")
        // Saved (or nothing to save): the keys are in the app's private settings now.
        file.delete()
        return incoming.size
    }

    /** Whether chats show tool calls/results and system entries as well as the conversation. */
    fun showToolMessages(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("showToolMessages", false)

    fun setShowToolMessages(context: Context, show: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("showToolMessages", show).apply()
    }

    /** Session groups hidden from the list (none by default). */
    fun hiddenSessionGroups(context: Context): Set<SessionGroup> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("hiddenSessionGroups", emptySet()).orEmpty()
            .mapNotNull { name -> SessionGroup.entries.firstOrNull { it.name == name } }.toSet()

    fun setHiddenSessionGroups(context: Context, hidden: Set<SessionGroup>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet("hiddenSessionGroups", hidden.map { it.name }.toSet()).apply()
    }

    /** The model chosen for one session (see [sessionModelKey]); null means the profile's default. */
    /** The unsent text in a chat ([key] from [sessionModelKey]); "" if none. */
    fun draft(context: Context, key: String): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("draft|$key", null).orEmpty()

    fun setDraft(context: Context, key: String, text: String) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (text.isBlank()) edit.remove("draft|$key") else edit.putString("draft|$key", text)
        edit.apply()
    }

    fun sessionEdit(context: Context, key: String): SessionEdit? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("edit|$key", null)?.let(SessionEdit::decode)

    /** Commit the edit intent and draft together before starting either network write. */
    fun saveEdit(context: Context, key: String, intent: SessionEdit?, text: String) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (intent == null) editor.remove("edit|$key") else editor.putString("edit|$key", intent.encode())
        if (text.isEmpty()) editor.remove("draft|$key") else editor.putString("draft|$key", text)
        check(editor.commit()) { "Couldn't save the edited draft." }
    }

    /** When you last had a chat open (epoch ms), for the list's "new" mark; null if never. */
    fun lastOpened(context: Context, profileSlug: String, sessionId: String): Long? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("opened|$profileSlug|$sessionId", 0L).takeIf { it > 0 }

    fun setLastOpened(context: Context, profileSlug: String, sessionId: String, at: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("opened|$profileSlug|$sessionId", at).apply()
    }

    /** Where you were reading in a chat, or null for the newest message. */
    fun readingPosition(context: Context, key: String): ReadingPosition? =
        ReadingPosition.decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("position|$key", null))

    fun setReadingPosition(context: Context, key: String, position: ReadingPosition?) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (position == null) edit.remove("position|$key") else edit.putString("position|$key", position.encode())
        edit.apply()
    }

    fun sessionModel(context: Context, key: String): ModelChoice? =
        ModelChoice.decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null))

    fun setSessionModel(context: Context, key: String, choice: ModelChoice?) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (choice == null) edit.remove(key) else edit.putString(key, choice.encode())
        edit.apply()
    }

    fun setActiveProfile(context: Context, slug: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("activeProfile", slug).apply()
    }

}

/** Profile slugs as Hermes names them: lowercase letters, digits, `-` and `_`. */
fun isValidProfileSlug(slug: String): Boolean = Regex("[a-z0-9][a-z0-9_-]*").matches(slug)

/** A plain `http://` URL: allowed (for a LAN server), but the API key then travels unencrypted. */
fun isCleartextUrl(raw: String): Boolean = raw.trim().startsWith("http://", ignoreCase = true)

const val CLEARTEXT_MESSAGE = "Plain http:// sends your API key unencrypted. Use it only on a trusted network or over Tailscale."

/** Trims, drops trailing slashes and defaults to `https://` when no scheme was typed. */
fun normalizeUrl(raw: String): String {
    val url = raw.trim().trimEnd('/')
    if (url.isEmpty()) return url
    val hasScheme = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
    return if (hasScheme) url else "https://$url"
}
