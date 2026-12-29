package com.campus.assistant.data.electricity

import kotlinx.coroutines.CompletableDeferred
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 只监听 127.0.0.1 的一次性回调服务，对应参考项目 astrbot_plugin_electricity_monitor 的
 * GET /electricity-monitor/qr/callback/{token}?ymCode=... 回调处理逻辑（core/qr_auth.py）：
 * - token 一次性有效，与当前等待中的授权流程匹配才接受；
 * - 优先取 ymCode，缺失时取 code；两者都为空视为拒绝；
 * - 成功后返回一段简单中文 HTML，并完成 [Callback]；无效/过期 token 返回 410。
 *
 * 说明：回调地址是 http://127.0.0.1:端口，因此要求“校园助手”和“易校园”在同一台手机上完成扫码授权。
 */
class ElectricityQrServer(
    private val preferredPort: Int = DEFAULT_PORT,
    private val host: String = "127.0.0.1"
) {
    data class Callback(
        val code: String,
        val authType: String = "",
        val platform: String = "",
        val schoolCode: String = ""
    )

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val running = AtomicBoolean(false)

    @Volatile
    private var boundPortValue: Int = 0

    @Volatile
    private var expectedToken: String = ""

    @Volatile
    private var pending: CompletableDeferred<Callback>? = null

    val boundPort: Int get() = boundPortValue

    val isRunning: Boolean get() = running.get()

    @Synchronized
    fun start(): Boolean {
        if (running.get()) return true
        val ss = open()
        if (ss == null) return false
        serverSocket = ss
        boundPortValue = ss.localPort
        running.set(true)
        acceptThread = Thread({ acceptLoop(ss) }, "electricity-qr-server").apply {
            isDaemon = true
            start()
        }
        return true
    }

    private fun open(): ServerSocket? {
        val address = InetAddress.getByName(host)
        if (preferredPort > 0) {
            try {
                return ServerSocket(preferredPort, 8, address)
            } catch (_: Exception) {
                // 端口被占用时退回系统分配的临时端口，二维码里的 callbackUrl 会使用实际端口
            }
        }
        return try {
            ServerSocket(0, 8, address)
        } catch (_: Exception) {
            null
        }
    }

    /** 开始等待指定 token 的回调；重复调用会取消上一个等待。 */
    fun begin(token: String): CompletableDeferred<Callback> {
        pending?.cancel()
        val d = CompletableDeferred<Callback>()
        expectedToken = token
        pending = d
        return d
    }

    fun cancel() {
        pending?.cancel()
        pending = null
        expectedToken = ""
    }

    @Synchronized
    fun close() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        cancel()
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running.get()) {
            val socket = try {
                ss.accept()
            } catch (_: SocketException) {
                break
            } catch (_: Exception) {
                continue
            }
            try {
                socket.soTimeout = 5000
                handle(socket)
            } catch (_: Exception) {
            } finally {
                try {
                    socket.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun handle(socket: Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        // 读取并丢弃请求头（限制行数，避免异常客户端占住线程）
        var count = 0
        while (count < 64) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            count++
        }
        val parts = requestLine.split(" ")
        val method = parts.getOrElse(0) { "" }
        val target = parts.getOrElse(1) { "" }
        val out = socket.getOutputStream()
        if (method != "GET" && method != "HEAD") {
            respond(out, 405, "请求方式不支持", "请重新扫码。", head = method == "HEAD")
            return
        }
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "")
        if (path == PROBE_PATH) {
            respond(out, 200, "服务正常", "易校园扫码回调服务运行中。", head = method == "HEAD")
            return
        }
        if (!path.startsWith("${ElectricityQrAuth.CALLBACK_PATH}/")) {
            respond(out, 404, "页面不存在", "请从校园 App 内重新打开二维码授权。", head = method == "HEAD")
            return
        }
        val token = path.removePrefix("${ElectricityQrAuth.CALLBACK_PATH}/").trim('/')
        val wait = pending
        val expected = expectedToken
        if (wait == null || expected.isEmpty() || token != expected) {
            respond(out, 410, "二维码已失效", "请在校园 App 内刷新二维码后重新扫码。", head = method == "HEAD")
            return
        }
        val params = parseQuery(query)
        val code = (params["ymCode"] ?: params["code"] ?: "").trim()
        pending = null
        expectedToken = ""
        if (code.isEmpty()) {
            respond(
                out, 200, "授权未完成",
                "易校园没有返回授权码，请重新扫码。", head = method == "HEAD"
            )
            wait.completeExceptionally(IllegalStateException("易校园没有返回授权码，请重新扫码"))
            return
        }
        respond(
            out, 200, "授权已收到",
            "授权已收到，正在验证登录态，请返回校园 App 查看结果。", head = method == "HEAD"
        )
        wait.complete(
            Callback(
                code = code,
                authType = params["authType"].orEmpty(),
                platform = params["platform"].orEmpty(),
                schoolCode = params["schoolCode"].orEmpty()
            )
        )
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val i = pair.indexOf('=')
            val rawKey = if (i >= 0) pair.substring(0, i) else pair
            val rawValue = if (i >= 0) pair.substring(i + 1) else ""
            val key = decode(rawKey)
            val value = decode(rawValue)
            if (key.isNotEmpty() && !out.containsKey(key)) out[key] = value
        }
        return out
    }

    private fun decode(v: String): String =
        runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)

    private fun respond(out: OutputStream, status: Int, title: String, detail: String, head: Boolean = false) {
        val body = "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>易校园扫码登录</title>" +
            "<body style=\"font-family:system-ui,sans-serif;padding:32px;max-width:620px;margin:auto\">" +
            "<h2>${htmlEscape(title)}</h2><p>${htmlEscape(detail)}</p>" +
            "<p>现在可以关闭此页面，返回校园 App 查看结果。</p></body></html>"
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            else -> "Gone"
        }
        val header = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        if (!head) out.write(bytes)
        out.flush()
    }

    private fun htmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    companion object {
        const val DEFAULT_PORT = 6190
        const val PROBE_PATH = "/electricity-monitor/qr/health"
    }
}
