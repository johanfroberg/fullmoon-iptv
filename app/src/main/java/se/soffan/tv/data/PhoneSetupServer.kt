package se.soffan.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * En liten webbserver på TV:n som visar ett formulär för mobilen.
 * Mobilen skannar QR-koden → fyller i uppgifterna → TV:n tar emot dem.
 * Körs bara medan inställningsskärmen är öppen, och bara i det lokala nätverket.
 */
class PhoneSetupServer(
    private val initial: Config?,
    private val onReceived: (Config) -> Unit,
) {
    private val token: String = buildString {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val rnd = SecureRandom()
        repeat(10) { append(chars[rnd.nextInt(chars.length)]) }
    }

    /** Startar servern och anropar [onUrl] med adressen (för QR-koden). Körs tills coroutinen avbryts. */
    suspend fun run(onUrl: (String?) -> Unit) = withContext(Dispatchers.IO) {
        val ip = localIp()
        if (ip == null) {
            withContext(Dispatchers.Main) { onUrl(null) }
            return@withContext
        }
        val server = ServerSocket(0).apply { soTimeout = 1000 }
        val url = "http://$ip:${server.localPort}/$token"
        withContext(Dispatchers.Main) { onUrl(url) }
        try {
            coroutineScope {
                while (isActive) {
                    val socket = try {
                        server.accept()
                    } catch (e: SocketTimeoutException) {
                        continue
                    }
                    launch { runCatching { handle(socket) } }
                }
            }
        } finally {
            runCatching { server.close() }
        }
    }

    private suspend fun handle(socket: Socket) = socket.use { s ->
        s.soTimeout = 10_000
        val input = BufferedInputStream(s.getInputStream())
        val requestLine = readLine(input) ?: return@use
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty().substringBefore('?')
        val out = s.getOutputStream()

        fun respond(code: String, html: String) {
            val body = html.toByteArray(Charsets.UTF_8)
            out.write(
                ("HTTP/1.1 $code\r\nContent-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            out.write(body)
            out.flush()
        }

        if (path != "/$token") {
            respond("404 Not Found", page("Fel adress", "<p>Skanna QR-koden på TV:n igen.</p>"))
            return@use
        }
        when (method) {
            "GET" -> respond("200 OK", formPage())
            "POST" -> {
                val length = headers["content-length"]?.toIntOrNull()?.coerceAtMost(64_000) ?: 0
                val body = ByteArray(length)
                var read = 0
                while (read < length) {
                    val n = input.read(body, read, length - read)
                    if (n < 0) break
                    read += n
                }
                val form = parseForm(String(body, 0, read, Charsets.UTF_8))
                val cfg = toConfig(form)
                if (cfg == null) {
                    respond("200 OK", formPage("Fyll i server, användarnamn och lösenord (eller en M3U-länk)."))
                } else {
                    respond("200 OK", page("Klart! ✓", "<p>Uppgifterna är skickade. Titta på TV:n – ${se.soffan.tv.BuildConfig.APP_NAME} ansluter nu.</p>"))
                    withContext(Dispatchers.Main) { onReceived(cfg) }
                }
            }
            else -> respond("405 Method Not Allowed", page("Fel", ""))
        }
    }

    private fun toConfig(f: Map<String, String>): Config? {
        val type = if (f["type"] == "m3u") SourceType.M3U else SourceType.XTREAM
        val server = f["server"].orEmpty().trim()
        val user = f["user"].orEmpty().trim()
        // Tomt lösenord = behåll det gamla (lösenordet skickas aldrig till mobilen).
        val pass = f["pass"].orEmpty().ifEmpty { initial?.pass.orEmpty() }
        val m3u = f["m3u"].orEmpty().trim()
        if (type == SourceType.XTREAM && (server.isEmpty() || user.isEmpty() || pass.isEmpty())) return null
        if (type == SourceType.M3U && m3u.isEmpty()) return null
        val base = initial ?: Config(type)
        return base.copy(
            type = type,
            server = server,
            user = user,
            pass = pass,
            m3uUrl = m3u,
            languages = f["languages"].orEmpty().trim(),
            teams = f["teams"].orEmpty().trim(),
            categoryFilter = f["filter"].orEmpty().trim(),
            tmdbKey = f["tmdb"]?.trim()?.ifEmpty { null } ?: base.tmdbKey,
        )
    }

    // ---------- HTML ----------

    private fun esc(s: String?) = s.orEmpty()
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(title: String, inner: String) = """
<!doctype html><html lang="sv"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${se.soffan.tv.BuildConfig.APP_NAME}</title>
<style>
 body{margin:0;font-family:-apple-system,system-ui,sans-serif;background:#111;color:#eee;padding:20px}
 h1{color:#FF6B3D;font-size:24px;margin:0 0 4px} h2{font-size:18px;margin:0 0 16px;color:#ccc;font-weight:500}
 label{display:block;margin:14px 0 6px;font-size:14px;color:#aaa}
 input[type=text],input[type=password],input[type=url]{width:100%;box-sizing:border-box;padding:12px;font-size:16px;border-radius:8px;border:1px solid #444;background:#222;color:#fff}
 .seg{display:flex;gap:8px;margin-top:6px} .seg label{flex:1;margin:0;background:#222;border:1px solid #444;border-radius:8px;padding:12px;text-align:center;color:#eee}
 .seg input{display:none} .seg input:checked+span{color:#FF6B3D;font-weight:700}
 button{margin-top:24px;width:100%;padding:14px;font-size:17px;font-weight:700;border:0;border-radius:10px;background:#FF6B3D;color:#fff}
 .err{background:#4a1b12;color:#ffb39c;padding:10px;border-radius:8px;margin-bottom:10px} small{color:#888}
</style></head><body><h1>${se.soffan.tv.BuildConfig.APP_NAME}</h1><h2>$title</h2>$inner</body></html>
""".trimIndent()

    private fun formPage(error: String? = null): String {
        val c = initial
        val isM3u = c?.type == SourceType.M3U
        val inner = """
${error?.let { "<div class=\"err\">${esc(it)}</div>" } ?: ""}
<form method="post" accept-charset="utf-8">
 <label>Typ av källa</label>
 <div class="seg">
  <label><input type="radio" name="type" value="xtream" ${if (!isM3u) "checked" else ""}><span>Xtream Codes</span></label>
  <label><input type="radio" name="type" value="m3u" ${if (isM3u) "checked" else ""}><span>M3U-länk</span></label>
 </div>
 <label>Server (Xtream)</label>
 <input type="url" name="server" placeholder="http://exempel.com:8080" value="${esc(c?.server)}" autocapitalize="off" autocorrect="off">
 <label>Användarnamn</label>
 <input type="text" name="user" value="${esc(c?.user)}" autocapitalize="off" autocorrect="off">
 <label>Lösenord ${if (!c?.pass.isNullOrEmpty()) "<small>(lämna tomt för att behålla)</small>" else ""}</label>
 <input type="password" name="pass" autocapitalize="off" autocorrect="off">
 <label>M3U-länk (om du valt M3U)</label>
 <input type="url" name="m3u" value="${esc(c?.m3uUrl)}" autocapitalize="off" autocorrect="off">
 <label>Språk att visa <small>(t.ex. SV, EN – tomt = alla)</small></label>
 <input type="text" name="languages" value="${esc(c?.languages ?: Config.DEFAULT_LANGUAGES)}" autocapitalize="characters">
 <label>Mina lag <small>(t.ex. Timrå, GIF Sundsvall)</small></label>
 <input type="text" name="teams" value="${esc(c?.teams)}">
 <label>Kategorifilter <small>(valfritt, t.ex. SE, EN)</small></label>
 <input type="text" name="filter" value="${esc(c?.categoryFilter)}" autocapitalize="characters">
 <label>TMDB API-nyckel <small>(${if (se.soffan.tv.BuildConfig.TMDB_KEY.isNotBlank()) "valfritt – lämna tomt så används appens inbyggda nyckel" else "valfritt – lämna tomt för att behålla"})</small></label>
 <input type="text" name="tmdb" autocapitalize="off" autocorrect="off">
 <button type="submit">Skicka till TV:n</button>
</form>
"""
        return page("Ställ in från mobilen", inner)
    }

    // ---------- hjälpare ----------

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString(Charsets.UTF_8.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 8192) break
        }
        return buf.toString(Charsets.UTF_8.name())
    }

    private fun parseForm(body: String): Map<String, String> =
        body.split('&').filter { it.isNotEmpty() }.associate { pair ->
            val k = pair.substringBefore('=')
            val v = pair.substringAfter('=', "")
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    companion object {
        /** TV:ns adress i hemnätverket, t.ex. 192.168.50.214. */
        fun localIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
