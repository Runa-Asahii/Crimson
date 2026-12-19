package com.barroute.app

import androidx.room.Room
import com.barroute.data.crypto.KeyStoreCryptoManager
import com.barroute.data.db.BarRouteDatabase
import com.barroute.data.prefs.AppPreferencesRepository
import com.barroute.data.repository.BackupRepository
import com.barroute.data.repository.Repository
import com.barroute.engine.model.decode
import com.barroute.engine.model.encode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 应用更新偏好必须是本机字段：不推进 preferences 同步时间戳，不进备份，恢复备份时保留本机值。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppUpdateIsolationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun unzipPrefs(zip: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "preferences.json") return z.readBytes().toString(Charsets.UTF_8)
            }
        }
        error("备份缺少 preferences.json")
    }

    private suspend fun prefStamp(db: BarRouteDatabase) =
        db.syncDao().meta().firstOrNull { it.tableName == "preferences" }

    private suspend fun awaitStampChange(db: BarRouteDatabase, previousHash: String?) =
        withTimeout(3000) {
            while (prefStamp(db)?.contentHash == previousHash) delay(25)
            prefStamp(db)
        }

    @Test fun updatePreferencesAreLocalOnly() = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(context, BarRouteDatabase::class.java).build()
        try {
            val repo = Repository(context, db, KeyStoreCryptoManager(), AppPreferencesRepository(context))
            repo.start()
            repo.prefs.change { it.copy(theme = 1) }
            val before = awaitStampChange(db, null)
            assertNotNull(before)
            repo.prefs.change {
                it.copy(autoCheckAppUpdates = true, ignoredUpdateVersion = "1.4.0", lastUpdateCheckAt = 123456L, lastNotifiedUpdateVersion = "1.4.0")
            }
            delay(200)
            val after = prefStamp(db)
            assertEquals("修改本机更新偏好不应推进 preferences 同步记录", before, after)
            repo.prefs.change { it.copy(theme = 2) }
            val updated = awaitStampChange(db, after?.contentHash)
            assertNotEquals("修改可同步偏好应推进 preferences 同步记录", after?.contentHash, updated?.contentHash)

            val backup = BackupRepository(repo)
            val out = ByteArrayOutputStream()
            backup.export(out, false)
            val exported = unzipPrefs(out.toByteArray())
            val decoded = decode<com.barroute.data.prefs.PreferencesState>(exported)
            assertFalse(decoded.autoCheckAppUpdates)
            assertEquals("", decoded.ignoredUpdateVersion)
            assertEquals(0L, decoded.lastUpdateCheckAt)
            assertEquals("", decoded.lastNotifiedUpdateVersion)
            assertEquals(2, decoded.theme)

            // 另一台设备的备份里即使带着更新偏好，恢复后也必须保留本机值
            val foreign = decoded.copy(autoCheckAppUpdates = false, ignoredUpdateVersion = "9.9.9", lastUpdateCheckAt = 777L, lastNotifiedUpdateVersion = "9.9.9", theme = 3)
            val foreignZip = ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(foreignZip).use { z ->
                ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { src ->
                    while (true) {
                        val e = src.nextEntry ?: break
                        z.putNextEntry(java.util.zip.ZipEntry(e.name))
                        if (e.name == "preferences.json") z.write(encode(foreign).toByteArray()) else src.copyTo(z)
                        z.closeEntry()
                    }
                }
            }
            withContext(Dispatchers.IO) { backup.restore(ByteArrayInputStream(foreignZip.toByteArray())) }
            val restored = repo.prefs.flow.first()
            assertTrue(restored.autoCheckAppUpdates)
            assertEquals("1.4.0", restored.ignoredUpdateVersion)
            assertEquals(123456L, restored.lastUpdateCheckAt)
            assertEquals("1.4.0", restored.lastNotifiedUpdateVersion)
            assertEquals(3, restored.theme)

            // Regression for [ROB-01]: includeKeys=true preserves extraHeaders & encryptedApiKey; includeKeys=false strips both
            // Robolectric lacks AndroidKeyStore; inject an ephemeral JVM AES-256 SecretKey into cachedKey for round-trip encryption testing.
            val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            KeyStoreCryptoManager::class.java.getDeclaredField("cachedKey").apply {
                isAccessible = true
                set(repo.crypto, key)
            }
            val profileId = com.barroute.engine.model.newId()
            val secretHeaders = mapOf("X-Custom-Auth" to "header-secret")
            val encKey = repo.crypto.encrypt("sk-backup-test")
            val profile =
                com.barroute.engine.model.ConnectionProfile(
                    id = profileId,
                    name = "BackupKeyTest",
                    providerType = com.barroute.engine.model.ProviderType.OPENAI_COMPAT,
                    baseUrl = "https://example.com/v1",
                    encryptedApiKey = encKey,
                    extraHeaders = secretHeaders,
                    modelId = "gpt-test",
                    createdAt = 1L,
                    updatedAt = 1L,
                )
            repo.update { put(profile) }
            val withKeysOut = ByteArrayOutputStream()
            backup.export(withKeysOut, true)
            repo.update { without(profile) }
            withContext(Dispatchers.IO) { backup.restore(ByteArrayInputStream(withKeysOut.toByteArray())) }
            val restoredWithKeys = repo.current.profiles.single { it.id == profileId }
            assertEquals(secretHeaders, restoredWithKeys.extraHeaders)
            assertEquals("sk-backup-test", repo.crypto.decrypt(restoredWithKeys.encryptedApiKey))

            val withoutKeysOut = ByteArrayOutputStream()
            backup.export(withoutKeysOut, false)
            withContext(Dispatchers.IO) { backup.restore(ByteArrayInputStream(withoutKeysOut.toByteArray())) }
            val restoredWithoutKeys = repo.current.profiles.single { it.id == profileId }
            assertTrue("不含密钥恢复必须清空 extraHeaders", restoredWithoutKeys.extraHeaders.isEmpty())
            assertNull("不含密钥恢复必须清空 encryptedApiKey", restoredWithoutKeys.encryptedApiKey)
        } finally {
            db.close()
        }
    }

    @Test
    fun findRealTagIgnoresQuotedAngleBracketsAndTemplates() {
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html><body data-x='><head>'>x</body></html>",
                "head",
            )
        )
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                """<!doctype html><html><body data-x="><head>">x</body></html>""",
                "head",
            )
        )
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html><template><head></head></template><body>x</body></html>",
                "head",
            )
        )
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html><!-- <head> --><body>x</body></html>",
                "head",
            )
        )
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html><template><template></template><head></head></template><body>x</body></html>",
                "head",
            )
        )
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html><svg><svg></svg><head></head></svg><body>x</body></html>",
                "head",
            )
        )
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html><template/><head></head></template><body>x</body></html>",
                "head",
            )
        )
        assertNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html x=a'b><body><script>/*'><head>*/</script></body></html>",
                "head",
            )
        )
        assertTrue(
            com.barroute.app.sandbox.frontendCsp(true).contains("connect-src 'self'")
        )
        assertNotNull(
            com.barroute.app.sandbox.findRealTag(
                "<!doctype html><html><head><title>t</title></head><body>x</body></html>",
                "head",
            )
        )
    }
}
