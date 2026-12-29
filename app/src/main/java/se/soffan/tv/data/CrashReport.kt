package se.soffan.tv.data

import android.content.Context
import android.os.Build
import se.soffan.tv.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sparar orsaken när appen kraschar, så att den kan visas (som QR-kod) nästa gång appen startar.
 * Inget skickas någonstans automatiskt.
 */
object CrashReport {
    private const val FILE = "senaste_krasch.txt"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { File(app.filesDir, FILE).writeText(describe(error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Senaste kraschrapporten, eller null. Tas bort när den lästs. */
    fun take(context: Context): String? {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return null
        val text = runCatching { f.readText() }.getOrNull()
        f.delete()
        return text?.takeIf { it.isNotBlank() }
    }

    private fun describe(error: Throwable): String {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        // De viktigaste raderna: felmeddelandena ("Caused by") och appens egna rader
        val lines = sw.toString().lines()
        val picked = lines.filterIndexed { i, l ->
            i < 6 || l.startsWith("Caused by") || "se.soffan" in l
        }.take(40)
        val head = "${BuildConfig.APP_NAME} ${BuildConfig.VERSION_NAME} · " +
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · " +
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        return (head + "\n" + picked.joinToString("\n") { it.trim() }).take(1800)
    }
}
