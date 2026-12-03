package com.mudita.mmd.samples.hermes

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

// Keys here are dummies; assertions compare them without printing stored settings.
class KeyVaultTest {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = AesGcmCipher { key }

    /** SharedPreferences stand-in: commits are atomic; [failCommits] lists commit numbers (1-based) that fail. */
    private class FakeIO(initial: Map<String, String>, val failCommits: Set<Int> = emptySet()) : SettingsIO {
        val data = initial.toMutableMap()
        var commits = 0
        override fun getString(key: String) = data[key]
        override fun commit(puts: Map<String, String>, removes: Set<String>): Boolean {
            commits++
            if (commits in failCommits) return false
            data.putAll(puts)
            removes.forEach { data.remove(it) }
            return true
        }
    }

    private val others = mapOf(
        "baseUrl" to "https://hermes.example.ts.net",
        "activeProfile" to "test",
        "draft|https://hermes.example.ts.net|test|s1" to "half-typed message",
    )

    private fun legacyOnly() = FakeIO(others + (LEGACY_KEY_PREF to "dummy-default-key"))

    private fun plainProfiles(failCommits: Set<Int> = emptySet()) = FakeIO(
        others + (
            PROFILES_PREF to """[{"slug":"","apiKey":"dummy-default-key"},
                {"slug":"test","apiKey":"dummy-test-key","displayName":"Test"},
                {"slug":"researcher","apiKey":"dummy-research-key"}]"""
            ),
        failCommits,
    )

    private fun noPlaintextLeft(io: FakeIO): Boolean =
        io.data.values.none { "dummy-" in it } && LEGACY_KEY_PREF !in io.data

    private fun keys(io: FakeIO) = openProfiles(io, cipher).associate { it.slug to it.apiKey }

    @Test fun theLegacySingleKeyBecomesTheDefaultProfilesEncryptedKey() {
        val io = legacyOnly()
        assertEquals(KeyMigration.DONE, migratePlaintextKeys(io, cipher))
        assertTrue(noPlaintextLeft(io))
        assertEquals(mapOf("" to "dummy-default-key"), keys(io))
    }

    @Test fun profilesAreEncryptedAndEverythingElseIsKept() {
        val io = plainProfiles()
        assertEquals(KeyMigration.DONE, migratePlaintextKeys(io, cipher))
        assertTrue(noPlaintextLeft(io))
        assertEquals(mapOf("" to "dummy-default-key", "test" to "dummy-test-key", "researcher" to "dummy-research-key"), keys(io))
        assertEquals("Test", openProfiles(io, cipher).first { it.slug == "test" }.displayName)
        others.forEach { (k, v) -> assertEquals(v, io.data[k]) }
        assertEquals(KeyMigration.NOTHING_TO_DO, migratePlaintextKeys(io, cipher))
    }

    @Test fun anInterruptionBeforeRemovingPlaintextIsResumedSafely() {
        // The second commit (removing plaintext) fails, as if the app died there.
        val io = plainProfiles(failCommits = setOf(2))
        assertEquals(KeyMigration.INCOMPLETE, migratePlaintextKeys(io, cipher))
        // Both copies are there and the keys still load.
        val stored = parseStoredProfiles(io.data[PROFILES_PREF])
        assertTrue(stored.all { it.plainKey.isNotEmpty() && it.sealedKey.isNotEmpty() })
        assertEquals("dummy-test-key", keys(io)["test"])
        // The next start finishes it.
        assertEquals(KeyMigration.DONE, migratePlaintextKeys(io, cipher))
        assertTrue(noPlaintextLeft(io))
        assertEquals("dummy-test-key", keys(io)["test"])
    }

    @Test fun aFailedFirstWriteChangesNothing() {
        val io = plainProfiles(failCommits = setOf(1))
        val before = io.data.toMap()
        assertEquals(KeyMigration.INCOMPLETE, migratePlaintextKeys(io, cipher))
        assertEquals(before, io.data)
        assertEquals(KeyMigration.DONE, migratePlaintextKeys(io, cipher))
        assertTrue(noPlaintextLeft(io))
    }

    @Test fun aKeystoreFailureKeepsThePlaintextUntilItWorks() {
        val broken = object : KeyCipher {
            override fun encrypt(plain: String): String = throw IllegalStateException("keystore unavailable")
            override fun decrypt(sealed: String): String = throw IllegalStateException("keystore unavailable")
        }
        val io = legacyOnly()
        val before = io.data.toMap()
        assertEquals(KeyMigration.INCOMPLETE, migratePlaintextKeys(io, broken))
        assertEquals(before, io.data)
        assertEquals("dummy-default-key", openProfiles(io, broken).first().apiKey)
        assertEquals(KeyMigration.DONE, migratePlaintextKeys(io, cipher))
    }

    @Test fun plaintextIsKeptWhenTheEncryptedCopyDoesntVerify() {
        val wrong = object : KeyCipher {
            override fun encrypt(plain: String) = cipher.encrypt(plain)
            override fun decrypt(sealed: String) = cipher.decrypt(sealed) + "x"
        }
        val io = plainProfiles()
        assertEquals(KeyMigration.INCOMPLETE, migratePlaintextKeys(io, wrong))
        assertTrue(parseStoredProfiles(io.data[PROFILES_PREF]).all { it.plainKey.isNotEmpty() })
    }

    @Test fun anEncryptedCopyFromALostKeystoreKeyIsReplacedFromPlaintext() {
        val io = plainProfiles(failCommits = setOf(2))
        migratePlaintextKeys(io, cipher)
        val newKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val fresh = AesGcmCipher { newKey }
        assertEquals(KeyMigration.DONE, migratePlaintextKeys(io, fresh))
        assertEquals("dummy-test-key", openProfiles(io, fresh).first { it.slug == "test" }.apiKey)
    }

    @Test fun anUnopenableKeyLoadsBlankAndReportsOnlyTheSlug() {
        val io = plainProfiles()
        migratePlaintextKeys(io, cipher)
        val other = AesGcmCipher { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        val reported = mutableListOf<String>()
        val opened = openProfiles(io, other) { reported += it }
        assertTrue(opened.all { it.apiKey.isEmpty() })
        assertEquals(listOf("", "test", "researcher"), reported)
        assertEquals("Test", opened.first { it.slug == "test" }.displayName)
    }

    @Test fun savedProfilesHoldOnlyCiphertext() {
        val json = sealProfiles(listOf(HermesProfile("", "dummy-default-key"), HermesProfile("test", "dummy-test-key", "Test")), cipher)
        assertFalse("dummy-" in json)
        val o = JSONArray(json).getJSONObject(1)
        assertFalse(o.has("apiKey"))
        assertTrue(o.getString("apiKeySealed").startsWith("v1:"))
        val io = FakeIO(mapOf(PROFILES_PREF to json))
        assertEquals(mapOf("" to "dummy-default-key", "test" to "dummy-test-key"), keys(io))
    }

    @Test fun eachEncryptionUsesAFreshIv() =
        assertTrue(cipher.encrypt("dummy-default-key") != cipher.encrypt("dummy-default-key"))

    @Test fun aProfileWithoutAKeyStaysWithout() {
        val io = FakeIO(mapOf(PROFILES_PREF to """[{"slug":"","apiKey":""},{"slug":"test","apiKey":"dummy-test-key"}]"""))
        assertEquals(KeyMigration.DONE, migratePlaintextKeys(io, cipher))
        assertEquals(mapOf("" to "", "test" to "dummy-test-key"), keys(io))
        assertEquals("", parseStoredProfiles(io.data[PROFILES_PREF]).first().sealedKey)
    }
}

class NewChatChooserTest {
    private val test = HermesProfile("test", "k", "Test")

    @Test fun theButtonNamesTheProfile() = assertEquals("New chat in Test", newChatLabel("Test"))

    @Test fun pickingAProfileCreatesOneChatThere() {
        val c = NewChatChooser()
        c.show(profileCount = 3)
        assertTrue(c.open)
        assertEquals(test, c.choose(test))
        assertFalse(c.open)
        assertNull(c.choose(test)) // a second pick of the closed menu creates nothing
    }

    @Test fun dismissingCreatesNone() {
        val c = NewChatChooser()
        c.show(profileCount = 2)
        c.dismiss()
        assertNull(c.choose(test))
    }

    @Test fun oneProfileHasNoChooser() {
        val c = NewChatChooser()
        c.show(profileCount = 1)
        assertFalse(c.open)
    }

    @Test fun onlyOneCreateRunsAtATime() {
        val c = NewChatChooser()
        assertTrue(c.beginCreate())
        assertFalse(c.beginCreate())
        c.show(profileCount = 3)
        assertFalse(c.open) // no chooser mid-create
        c.endCreate()
        assertTrue(c.beginCreate())
    }
}
