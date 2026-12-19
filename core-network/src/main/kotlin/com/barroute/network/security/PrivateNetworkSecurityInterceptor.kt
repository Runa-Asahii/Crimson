package com.barroute.network.security

import com.barroute.engine.model.ConnectionProfile
import com.barroute.network.sync.SyncCryptoEnvelope
import java.io.IOException
import java.net.InetAddress
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class ClearTextBlockedException(val origin: String) : IOException("禁止公网明文 HTTP")

class PrivateNetworkSecurityInterceptor : Interceptor {
    companion object {
        fun local(host: String): Boolean {
            val h = host.lowercase().removeSurrounding("[", "]").trimEnd('.')
            if (h == "localhost" || h == "::1" || h.endsWith(".local")) return true
            if (SyncCryptoEnvelope.privateIp(h)) return true
            val parts = h.split('.')
            if (
                parts.size != 4 ||
                    parts.any { it.toIntOrNull() !in 0..255 || it.toInt().toString() != it }
            )
                return false
            val (a, b) = parts.map(String::toInt)
            return a == 127 ||
                a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127)
        }

        fun isPublicIp(addr: InetAddress): Boolean {
            val ip = addr.hostAddress?.substringBefore('%').orEmpty()
            if (ip.isBlank() || SyncCryptoEnvelope.privateIp(ip)) return false
            if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isMulticastAddress || addr.isSiteLocalAddress) {
                return false
            }
            val bytes = addr.address
            if (bytes.size == 4) {
                val b0 = bytes[0].toInt() and 255
                if (b0 == 0 || b0 >= 224) return false
            } else if (bytes.size == 16) {
                val s0 = ((bytes[0].toInt() and 255) shl 8) or (bytes[1].toInt() and 255)
                val s1 = ((bytes[2].toInt() and 255) shl 8) or (bytes[3].toInt() and 255)
                // IPv6 仅放行全球单播 2000::/3，并排除文档保留段 2001:db8::/32
                if ((s0 and 0xe000) != 0x2000) return false
                if (s0 == 0x2001 && s1 == 0x0db8) return false
            }
            return true
        }

        fun isPublicHost(host: String): Boolean {
            if (host.isBlank() || local(host)) return false
            val resolved = runCatching { InetAddress.getAllByName(host).toList() }.getOrNull() ?: return false
            return resolved.isNotEmpty() && resolved.all { isPublicIp(it) }
        }

        /**
         * 安全执行公网资源下载（生图外链 / 公共 Flux / Git 扩展归档）：
         * 关闭自动重定向，手工跟踪最多 5 跳；每一跳强制校验 HTTPS、非私网主机名、并经 DNS 解析锁定公网 IP，
         * 防止 302 重定向到 127.0.0.1/局域网或 DNS 重绑定 SSRF。
         * 仅在 `allowSameLanOrigin` 匹配首跳 `(scheme, host, port)` 时放行同源局域网生图回拉（不跟随重定向）。
         */
        fun executePublicRedirects(
            baseClient: OkHttpClient,
            initialRequest: Request,
            allowSameLanOrigin: Triple<String, String, Int>? = null,
            maxRedirects: Int = 5,
            hopAllowed: ((HttpUrl) -> Boolean)? = null,
        ): Response {
            var currentReq = initialRequest
            for (hop in 0..maxRedirects) {
                val url = currentReq.url
                if (hopAllowed != null && !hopAllowed(url)) throw IOException("已拦截非官方更新地址")
                val isSameLan =
                    hop == 0 &&
                        allowSameLanOrigin != null &&
                        url.scheme.equals(allowSameLanOrigin.first, ignoreCase = true) &&
                        url.host.equals(allowSameLanOrigin.second, ignoreCase = true) &&
                        url.port == allowSameLanOrigin.third &&
                        local(url.host)
                val callClient =
                    if (isSameLan) {
                        baseClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
                    } else {
                        if (!url.isHttps) throw ClearTextBlockedException(url.host)
                        if (local(url.host)) throw IOException("已拦截指向本机或局域网的重定向：${url.host}")
                        val resolved = InetAddress.getAllByName(url.host).toList()
                        if (resolved.isEmpty() || resolved.any { !isPublicIp(it) }) {
                            throw IOException("目标地址解析为非公网 IP，已安全拦截：${url.host}")
                        }
                        val pinnedDns =
                            object : Dns {
                                override fun lookup(hostname: String): List<InetAddress> =
                                    if (hostname.equals(url.host, ignoreCase = true)) resolved
                                    else throw IOException("意外的 DNS 主机请求：$hostname")
                            }
                        baseClient
                            .newBuilder()
                            .followRedirects(false)
                            .followSslRedirects(false)
                            .dns(pinnedDns)
                            .build()
                    }
                val resp = callClient.newCall(currentReq).execute()
                if (resp.code in listOf(301, 302, 303, 307, 308)) {
                    val loc = resp.header("Location")
                    resp.close()
                    if (isSameLan) throw IOException("局域网图像地址不允许重定向")
                    if (loc.isNullOrBlank()) throw IOException("重定向缺少 Location 头")
                    val nextUrl =
                        url.resolve(loc)
                            ?: loc.toHttpUrlOrNull()
                            ?: throw IOException("重定向目标地址无效")
                    currentReq =
                        currentReq
                            .newBuilder()
                            .url(nextUrl)
                            .removeHeader("Authorization")
                            .removeHeader("x-api-key")
                            .removeHeader("x-goog-api-key")
                            .removeHeader("Cookie")
                            .build()
                    continue
                }
                return resp
            }
            throw IOException("重定向次数过多")
        }

        fun verify(request: Request) {
            val url = request.url
            if (
                !url.isHttps &&
                    !local(url.host) &&
                    request.tag(ConnectionProfile::class.java)?.allowInsecurePublicHttp != true
            )
                throw ClearTextBlockedException(url.host)
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        verify(chain.request())
        return chain.proceed(chain.request())
    }
}

private val sharedBaseClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(PrivateNetworkSecurityInterceptor())
        .build()
}

/** 复用同一底层连接池与线程池的安全 OkHttpClient 实例，调用方可基于 `.newBuilder()` 轻量派生超时与重定向配置。 */
fun safeClient(): OkHttpClient = sharedBaseClient
