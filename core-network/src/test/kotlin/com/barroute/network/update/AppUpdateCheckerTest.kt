package com.barroute.network.update

import com.barroute.network.security.PrivateNetworkSecurityInterceptor
import java.io.File
import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdateCheckerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val apkName = "crimson-v1.4.0-android-universal.apk"
    private val apkBytes = "fake-apk-content-0123456789".toByteArray()

    private fun releaseJson(base: String, extra: String = "", withSums: Boolean = true): String {
        val sums = if (withSums) ",{\"name\":\"SHA256SUMS.txt\",\"browser_download_url\":\"$base/dl/SHA256SUMS.txt\",\"size\":1}" else ""
        return "{\"tag_name\":\"v1.4.0\",\"body\":\"更新说明\",\"published_at\":\"2026-12-01T00:00:00Z\"" + extra + ",\"assets\":[" +
            "{\"name\":\"crimson-v1.4.0-windows-x64-setup.exe\",\"browser_download_url\":\"$base/dl/setup.exe\",\"size\":1}," +
            "{\"name\":\"$apkName\",\"browser_download_url\":\"$base/dl/$apkName\",\"size\":" + apkBytes.size + "}" + sums + "]}"
    }

    /** 测试传输层：MockWebServer 是本机 HTTP，无法通过公网 HTTPS 校验，因此直接用普通客户端请求；白名单与 SSRF 逻辑单独测试。 */
    private fun checker(server: MockWebServer, current: String = "1.3.2") =
        AppUpdateChecker(
            current,
            OkHttpClient.Builder().followRedirects(false).build(),
            server.url("/repos/Runa-Asahii/Crimson/releases/latest").toString(),
        ) { c, r, _ -> c.newCall(r).execute() }

    private fun serve(server: MockWebServer, json: () -> String, sums: () -> String?, apk: () -> ByteArray) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("/releases/latest") -> MockResponse().setBody(json())
                    path.endsWith("SHA256SUMS.txt") -> sums()?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
                    path.endsWith(".apk") -> MockResponse().setBody(Buffer().write(apk()))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @Test fun semverAndPrerelease() {
        assertTrue(AppUpdateChecker.isNewer("v1.3.3", "1.3.2"))
        assertTrue(AppUpdateChecker.isNewer("1.10.0", "1.9.9"))
        assertTrue(AppUpdateChecker.isNewer("2.0.0", "1.99.0"))
        assertFalse(AppUpdateChecker.isNewer("1.3.2", "1.3.2"))
        assertFalse(AppUpdateChecker.isNewer("1.3.1", "v1.3.2"))
        assertFalse(AppUpdateChecker.isNewer("1.4.0-beta.1", "1.3.2"))
        assertFalse(AppUpdateChecker.isNewer("1.4", "1.3.2"))
        assertFalse(AppUpdateChecker.isNewer("01.4.0", "1.3.2"))
        assertEquals(listOf(1L, 3L, 2L), AppUpdateChecker.parseSemVer("V1.3.2"))
    }

    @Test fun throttleAndIgnoredVersion() {
        val day = AppUpdateChecker.DAY_MS
        assertFalse(AppUpdateChecker.autoCheckDue(false, 0, day * 3))
        assertTrue(AppUpdateChecker.autoCheckDue(true, 0, day * 3))
        assertFalse(AppUpdateChecker.autoCheckDue(true, 1000, 1000 + day - 1))
        assertTrue(AppUpdateChecker.autoCheckDue(true, 1000, 1000 + day))
        assertTrue(AppUpdateChecker.autoCheckDue(true, day * 9, 5))
        assertTrue(AppUpdateChecker.shouldPrompt(true, "1.4.0", "", false))
        assertFalse(AppUpdateChecker.shouldPrompt(true, "1.4.0", "v1.4.0", false))
        assertTrue(AppUpdateChecker.shouldPrompt(true, "1.4.0", "1.4.0", true))
        assertTrue(AppUpdateChecker.shouldPrompt(true, "1.5.0", "1.4.0", false))
        assertFalse(AppUpdateChecker.shouldPrompt(false, "1.5.0", "", true))
    }

    @Test fun releaseParsingFiltersDraftsAndPrereleases() {
        val r = AppUpdateChecker.parseRelease(releaseJson("https://github.com"))!!
        assertEquals("1.4.0", r.version)
        assertEquals(apkName, r.apk!!.name)
        assertNotNull(r.sums)
        assertNull(AppUpdateChecker.parseRelease(releaseJson("https://github.com", ",\"prerelease\":true")))
        assertNull(AppUpdateChecker.parseRelease(releaseJson("https://github.com", ",\"draft\":true")))
        assertNull(AppUpdateChecker.parseRelease("{\"tag_name\":\"v1.5.0-rc.1\",\"assets\":[]}"))
    }

    @Test fun sha256SumsFormats() {
        val h = "a".repeat(64)
        val text = "$h  $apkName\r\n" + "B".repeat(64) + " *./crimson-v1.4.0-windows-x64-portable.zip\n" + "c".repeat(64) + "  ./other\n"
        assertEquals(h, AppUpdateChecker.parseSha256Sums(text, apkName))
        assertEquals("b".repeat(64), AppUpdateChecker.parseSha256Sums(text, "crimson-v1.4.0-windows-x64-portable.zip"))
        assertNull(AppUpdateChecker.parseSha256Sums(text, "crimson-v1.4.0-android-universal.apk.idsig"))
        assertNull(AppUpdateChecker.parseSha256Sums("", apkName))
        val dup = "$h  dup.apk\n" + "b".repeat(64) + "  dup.apk\n"
        assertNull(AppUpdateChecker.parseSha256Sums(dup, "dup.apk"))
        for (badIp in listOf("64:ff9b::7f00:1", "fd12::1", "fe80::1", "::ffff:127.0.0.1", "2001:db8::1")) {
            assertFalse("$badIp 不应判为公网 IP", PrivateNetworkSecurityInterceptor.isPublicIp(java.net.InetAddress.getByName(badIp)))
        }
        assertTrue(PrivateNetworkSecurityInterceptor.isPublicIp(java.net.InetAddress.getByName("2606:4700:4700::1111")))
        val wlan = java.net.InetAddress.getByName("192.168.1.10") as java.net.Inet4Address
        val tun = java.net.InetAddress.getByName("192.168.50.2") as java.net.Inet4Address
        assertTrue(
            com.barroute.network.sync.LanSyncDiscovery.interfacePriority("wlan0", wlan).first <
                com.barroute.network.sync.LanSyncDiscovery.interfacePriority("tun0", tun).first
        )
    }

    @Test fun hopWhitelistAndSsrfGuards() {
        fun u(s: String) = s.toHttpUrl()
        assertTrue(AppUpdateChecker.apiHopAllowed(u("https://api.github.com/repos/Runa-Asahii/Crimson/releases/latest")))
        assertFalse(AppUpdateChecker.apiHopAllowed(u("https://github.com/Runa-Asahii/Crimson")))
        assertFalse(AppUpdateChecker.apiHopAllowed(u("http://api.github.com/x")))
        assertFalse(AppUpdateChecker.apiHopAllowed(u("https://api.github.com:8443/x")))
        assertFalse(AppUpdateChecker.apiHopAllowed(u("https://api.github.com./repos/Runa-Asahii/Crimson/releases/latest")))
        assertFalse(AppUpdateChecker.apiHopAllowed(u("https://user@api.github.com/repos/Runa-Asahii/Crimson/releases/latest")))
        assertTrue(AppUpdateChecker.apiHopAllowed(u("https://API.GITHUB.COM/repos/Runa-Asahii/Crimson/releases/latest")))
        assertTrue(AppUpdateChecker.downloadHopAllowed(0, u("https://github.com/Runa-Asahii/Crimson/releases/download/v1.4.0/$apkName")))
        assertFalse(AppUpdateChecker.downloadHopAllowed(0, u("https://github.com/evil/Crimson/releases/download/v1.4.0/$apkName")))
        assertFalse(AppUpdateChecker.downloadHopAllowed(0, u("https://objects.githubusercontent.com/x")))
        assertTrue(AppUpdateChecker.downloadHopAllowed(1, u("https://objects.githubusercontent.com/github-production-release-asset/1")))
        assertTrue(AppUpdateChecker.downloadHopAllowed(1, u("https://release-assets.githubusercontent.com/github-production-release-asset/1")))
        assertFalse(AppUpdateChecker.downloadHopAllowed(1, u("https://evil.example.com/a.apk")))
        assertFalse(AppUpdateChecker.downloadHopAllowed(1, u("http://objects.githubusercontent.com/a")))
        assertFalse(AppUpdateChecker.downloadHopAllowed(2, u("https://raw.githubusercontent.com/a")))

        // 真实安全执行器：HTTP、内网地址在发起连接前即被拦截；白名单拒绝同样拦截
        val client = OkHttpClient()
        for (bad in listOf("http://example.com/x", "https://127.0.0.1/x", "https://localhost/x", "https://192.168.0.2/x", "https://10.1.2.3/x")) {
            try {
                PrivateNetworkSecurityInterceptor.executePublicRedirects(client, okhttp3.Request.Builder().url(bad).build(), hopAllowed = { true }).close()
                fail("$bad 应被拦截")
            } catch (e: IOException) {
                // expected
            }
        }
        try {
            PrivateNetworkSecurityInterceptor.executePublicRedirects(
                client,
                okhttp3.Request.Builder().url("https://example.com/x").build(),
                hopAllowed = { false },
            ).close()
            fail("白名单拒绝时应拦截")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("非官方"))
        }
    }

    @Test fun mockReleaseCheckAndVerifiedDownload() {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            serve(server, { releaseJson(base) }, { AppUpdateChecker.sha256(apkBytes) + "  $apkName\n" }, { apkBytes })
            val c = checker(server)
            val result = c.check()
            assertTrue(result.available)
            assertEquals("1.4.0", result.release!!.version)
            val recorded = server.takeRequest()
            assertEquals("application/vnd.github+json", recorded.getHeader("Accept"))
            assertTrue(recorded.getHeader("User-Agent").orEmpty().startsWith("crimson/1.3.2 (+https://github.com/Runa-Asahii/Crimson)"))
            val dest = File(tmp.newFolder("updates"), apkName)
            var progressed = false
            val verified = c.downloadAndVerify(result.release!!, dest) { _, _ -> progressed = true }
            assertTrue(progressed)
            assertArrayEquals(apkBytes, dest.readBytes())
            assertEquals(AppUpdateChecker.sha256(apkBytes), verified.sha256)
            assertFalse(checker(server, "1.4.0").check().available)
        } finally {
            server.shutdown()
        }
    }

    @Test fun tamperedApkIsDeletedAndRejected() {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val good = AppUpdateChecker.sha256(apkBytes)
            serve(server, { releaseJson(base) }, { "$good  $apkName\n" }, { apkBytes.copyOf().also { it[3] = (it[3] + 1).toByte() } })
            val c = checker(server)
            val release = c.check().release!!
            val dest = File(tmp.newFolder("updates"), apkName)
            try {
                c.downloadAndVerify(release, dest)
                fail("篡改 1 字节必须校验失败")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("SHA-256"))
            }
            assertFalse("校验失败必须删除临时 APK", dest.exists())
        } finally {
            server.shutdown()
        }
    }

    @Test fun missingChecksumsDeletesAndRejects() {
        val server = MockWebServer()
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            serve(server, { releaseJson(base, withSums = false) }, { null }, { apkBytes })
            val c = checker(server)
            val release = c.check().release!!
            val dest = File(tmp.newFolder("updates"), apkName)
            dest.writeBytes(byteArrayOf(1))
            try {
                c.downloadAndVerify(release, dest)
                fail("缺失 SHA256SUMS.txt 必须拒绝")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("SHA256SUMS"))
            }
            assertFalse(dest.exists())

            // SHA256SUMS.txt 存在但没有该 APK 的条目
            serve(server, { releaseJson(base) }, { "0".repeat(64) + "  other-file.zip\n" }, { apkBytes })
            try {
                c.downloadAndVerify(c.check().release!!, dest)
                fail("缺少对应条目必须拒绝")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("SHA256SUMS"))
            }
            assertFalse(dest.exists())
        } finally {
            server.shutdown()
        }
    }
}
