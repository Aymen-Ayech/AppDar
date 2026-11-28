package tn.dartv.remote

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Mini serveur HTTP local (Wi-Fi de la maison uniquement) pour la télécommande web.
 * Toutes les routes /api/… exigent le code à 6 chiffres affiché sur la télé.
 */
class RemoteServer(private val api: Api) {

    interface Api {
        val pin: String
        fun page(): ByteArray
        fun handle(method: String, path: String, query: Map<String, String>): Response
    }

    class Response(val code: Int, val type: String, val body: ByteArray) {
        companion object {
            fun json(text: String, code: Int = 200) = Response(code, "application/json; charset=utf-8", text.toByteArray())
            fun png(bytes: ByteArray) = Response(200, "image/png", bytes)
            fun jpeg(bytes: ByteArray) = Response(200, "image/jpeg", bytes)
            fun error(code: Int, message: String) = json("{\"error\":${quote(message)}}", code)
        }
    }

    private var server: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(4)
    private var failures = 0
    private var lockedUntil = 0L
    private var lockouts = 0

    var port: Int = 0
        private set

    fun start(): Int {
        if (server != null) return port
        for (p in 8080..8090) {
            try {
                server = ServerSocket(p, 16, InetAddress.getByName("0.0.0.0"))
                port = p
                break
            } catch (_: Exception) {
            }
        }
        val s = server ?: return 0
        thread(name = "dartv-remote", isDaemon = true) {
            while (!s.isClosed) {
                val client = try { s.accept() } catch (_: Exception) { break }
                pool.execute { serve(client) }
            }
        }
        return port
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
    }

    /** Seuls les appareils du réseau local (Wi-Fi de la maison) sont acceptés. */
    private fun isLocal(socket: Socket): Boolean {
        val a = socket.inetAddress ?: return false
        return a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress
    }

    private fun serve(socket: Socket) {
        socket.use { sock ->
            if (!isLocal(sock)) return
            runCatching {
                sock.soTimeout = 10_000
                val input = BufferedInputStream(sock.getInputStream())
                val requestLine = readLine(input) ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val i = line.indexOf(':')
                    if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
                // On ignore le corps éventuel (tout passe par la query string).
                headers["content-length"]?.toIntOrNull()?.let { n -> input.skip(n.toLong().coerceAtMost(65_536)) }

                val parts = requestLine.split(' ')
                val method = parts.getOrElse(0) { "GET" }
                val target = parts.getOrElse(1) { "/" }
                val path = target.substringBefore('?')
                val query = parseQuery(target.substringAfter('?', ""))
                val out = sock.getOutputStream()

                when {
                    path == "/" || path == "/index.html" -> write(out, Response(200, "text/html; charset=utf-8", api.page()))
                    path == "/api" || path.startsWith("/api/") -> {
                        val now = System.currentTimeMillis()
                        val pin = headers["x-pin"] ?: query["pin"]
                        when {
                            now < lockedUntil -> write(out, Response.error(429, "Trop d'essais, patientez quelques minutes"))
                            pin != api.pin -> {
                                if (++failures >= 5) {
                                    // Blocage croissant : 1 min, 2 min, 4 min… (max 1 h)
                                    lockouts++
                                    lockedUntil = now + (60_000L shl (lockouts - 1).coerceAtMost(6))
                                    failures = 0
                                }
                                write(out, Response.error(401, "Code incorrect"))
                            }
                            else -> {
                                failures = 0
                                lockouts = 0
                                write(out, runCatching { api.handle(method, path, query) }
                                    .getOrElse { Response.error(500, it.message ?: "Erreur") })
                            }
                        }
                    }
                    else -> write(out, Response.error(404, "Introuvable"))
                }
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 8192) return null
        }
        return buf.toString("ISO-8859-1")
    }

    private fun parseQuery(q: String): Map<String, String> =
        q.split('&').filter { it.isNotEmpty() }.associate {
            val k = it.substringBefore('=')
            val v = it.substringAfter('=', "")
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    private fun write(out: OutputStream, r: Response) {
        val status = when (r.code) {
            200 -> "OK"; 401 -> "Unauthorized"; 404 -> "Not Found"; 429 -> "Too Many Requests"; else -> "Error"
        }
        val head = "HTTP/1.1 ${r.code} $status\r\n" +
            "Content-Type: ${r.type}\r\n" +
            "Content-Length: ${r.body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(r.body)
        out.flush()
    }

    companion object {
        fun quote(s: String): String = org.json.JSONObject.quote(s)
    }
}
