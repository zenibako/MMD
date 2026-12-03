package com.mudita.mmd.samples.hermes

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Profile API keys at rest: each is AES-256-GCM encrypted with a key that lives in the Android
 * Keystore and never leaves it. The settings keep only the ciphertext, as "v1:<iv>:<data>".
 */
interface KeyCipher {
    fun encrypt(plain: String): String

    /** The plain key; throws if [sealed] can't be opened (a lost Keystore key, a damaged value). */
    fun decrypt(sealed: String): String
}

/** AES-GCM with a fresh 12-byte IV per value, under the key [secretKey] supplies. */
class AesGcmCipher(private val secretKey: () -> SecretKey) : KeyCipher {
    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val b64 = Base64.getEncoder()
        return "$VERSION:${b64.encodeToString(cipher.iv)}:${b64.encodeToString(data)}"
    }

    override fun decrypt(sealed: String): String {
        val parts = sealed.split(':')
        require(parts.size == 3 && parts[0] == VERSION) { "Unknown sealed key format" }
        val b64 = Base64.getDecoder()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, b64.decode(parts[1])))
        return String(cipher.doFinal(b64.decode(parts[2])), Charsets.UTF_8)
    }

    companion object {
        const val VERSION = "v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}

/** The app's Keystore key, created on first use. */
object AndroidKeystoreKey {
    private const val ALIAS = "hermes_profile_keys_v1"
    private const val PROVIDER = "AndroidKeyStore"

    private var cached: SecretKey? = null

    @Synchronized
    fun get(): SecretKey {
        cached?.let { return it }
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let {
            cached = it
            return it
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey().also { cached = it }
    }
}

/** The settings store as the key code needs it: reads, and one atomic, durable write. */
interface SettingsIO {
    fun getString(key: String): String?

    /** Writes [puts] and removes [removes] in one commit; true once it's on disk. */
    fun commit(puts: Map<String, String>, removes: Set<String>): Boolean
}

/** Setting names: the profiles JSON, and the single key older builds kept. */
const val PROFILES_PREF = "profiles"
const val LEGACY_KEY_PREF = "apiKey"

/** One profile as stored: a plaintext key only in settings written before encryption. */
data class StoredProfile(val slug: String, val displayName: String, val plainKey: String, val sealedKey: String)

fun parseStoredProfiles(json: String?): List<StoredProfile> = json?.let { raw ->
    runCatching {
        JSONArray(raw).objects().map {
            StoredProfile(it.optString("slug"), it.optString("displayName"), it.optString("apiKey"), it.optString("apiKeySealed"))
        }
    }.getOrNull()
}.orEmpty()

fun writeStoredProfiles(profiles: List<StoredProfile>): String = JSONArray().apply {
    profiles.forEach {
        val o = JSONObject().put("slug", it.slug.trim())
        if (it.displayName.isNotBlank()) o.put("displayName", it.displayName.trim())
        if (it.plainKey.isNotEmpty()) o.put("apiKey", it.plainKey)
        if (it.sealedKey.isNotEmpty()) o.put("apiKeySealed", it.sealedKey)
        put(o)
    }
}.toString()

/** What a migration pass did. */
enum class KeyMigration {
    /** No plaintext key was stored. */
    NOTHING_TO_DO,

    /** Every key is encrypted and verified, and the plaintext is gone. */
    DONE,

    /** Stopped before removing plaintext (a failed write or Keystore error); safe to run again. */
    INCOMPLETE,
}

/**
 * Moves plaintext keys (in the profiles JSON, and the legacy single key, which belongs to the
 * default profile) to encrypted ones, in two commits so an interruption at any point leaves a
 * usable copy:
 * 1. add the encrypted key beside each plaintext one (plaintext untouched);
 * 2. re-read what was written, decrypt every encrypted key and compare it with its plaintext;
 *    only if all match, write the profiles without plaintext and drop the legacy key.
 * Running it again resumes: an encrypted copy that opens and matches is kept, one that
 * doesn't (e.g. a Keystore key lost after a restore) is replaced from the plaintext.
 */
fun migratePlaintextKeys(io: SettingsIO, cipher: KeyCipher): KeyMigration {
    val legacy = io.getString(LEGACY_KEY_PREF).orEmpty().trim()
    val stored = parseStoredProfiles(io.getString(PROFILES_PREF))
    if (stored.none { it.plainKey.isNotEmpty() } && legacy.isEmpty()) return KeyMigration.NOTHING_TO_DO

    // The legacy key is the default profile's, unless the profiles JSON already has one for it.
    val hasDefault = stored.any { it.slug.isEmpty() }
    val withLegacy = if (hasDefault) {
        stored.map { if (it.slug.isEmpty() && it.plainKey.isEmpty() && it.sealedKey.isEmpty()) it.copy(plainKey = legacy) else it }
    } else {
        listOf(StoredProfile("", "", legacy, "")) + stored
    }

    // Phase 1: an encrypted copy beside each plaintext key.
    val sealed = try {
        withLegacy.map { p ->
            if (p.plainKey.isEmpty() || opens(cipher, p.sealedKey, p.plainKey)) p else p.copy(sealedKey = cipher.encrypt(p.plainKey))
        }
    } catch (e: Exception) {
        return KeyMigration.INCOMPLETE
    }
    if (sealed != stored && !io.commit(mapOf(PROFILES_PREF to writeStoredProfiles(sealed)), emptySet())) {
        return KeyMigration.INCOMPLETE
    }

    // Phase 2: verify what was written, then remove the plaintext.
    val written = parseStoredProfiles(io.getString(PROFILES_PREF))
    val verified = written.size == sealed.size && written.all { p -> p.plainKey.isEmpty() || opens(cipher, p.sealedKey, p.plainKey) }
    if (!verified) return KeyMigration.INCOMPLETE
    val cleared = written.map { it.copy(plainKey = "") }
    return if (io.commit(mapOf(PROFILES_PREF to writeStoredProfiles(cleared)), setOf(LEGACY_KEY_PREF))) {
        KeyMigration.DONE
    } else {
        KeyMigration.INCOMPLETE
    }
}

/** Whether [sealed] decrypts to exactly [plain]. */
private fun opens(cipher: KeyCipher, sealed: String, plain: String): Boolean =
    sealed.isNotEmpty() && runCatching { cipher.decrypt(sealed) == plain }.getOrDefault(false)

/**
 * The profiles with their keys opened. A plaintext key (migration not finished) is used as is;
 * an encrypted one that won't open gives a blank key, so Settings asks for it again.
 * [onUnreadable] gets the slug only, never key material.
 */
fun openProfiles(io: SettingsIO, cipher: KeyCipher, onUnreadable: (String) -> Unit = {}): List<HermesProfile> {
    val legacy = io.getString(LEGACY_KEY_PREF).orEmpty().trim()
    val stored = parseStoredProfiles(io.getString(PROFILES_PREF))
    val opened = stored.map { p ->
        val key = when {
            p.plainKey.isNotEmpty() -> p.plainKey
            p.sealedKey.isNotEmpty() -> runCatching { cipher.decrypt(p.sealedKey) }.getOrElse {
                onUnreadable(p.slug)
                ""
            }
            else -> ""
        }
        HermesProfile(p.slug, key, p.displayName)
    }
    val default = opened.firstOrNull { it.isDefault }?.let { if (it.apiKey.isEmpty() && legacy.isNotEmpty()) it.copy(apiKey = legacy) else it }
        ?: HermesProfile("", legacy)
    return listOf(default) + opened.filterNot { it.isDefault }.distinctBy { it.slug }
}

/** The profiles JSON to save, every key encrypted; throws if the Keystore can't encrypt. */
fun sealProfiles(profiles: List<HermesProfile>, cipher: KeyCipher): String = writeStoredProfiles(
    profiles.map { p ->
        val key = p.apiKey.trim()
        val sealed = if (key.isEmpty()) "" else cipher.encrypt(key)
        check(key.isEmpty() || cipher.decrypt(sealed) == key) { "Encrypted key didn't verify" }
        StoredProfile(p.slug, p.displayName, "", sealed)
    },
)
