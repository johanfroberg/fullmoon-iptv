package se.soffan.tv.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import se.soffan.tv.BuildConfig
import java.io.File
import java.io.IOException

/** En ny version som finns att hämta. */
data class UpdateInfo(val versionCode: Long, val versionName: String, val apkUrl: String, val notes: String)

/**
 * Självuppdatering för vänversionen: läser update.json (från GitHub Releases),
 * laddar ner den nya APK-filen och öppnar Androids installationsruta.
 * I din egen version är UPDATE_URL tom och allt här är avstängt.
 */
object Updater {
    val enabled: Boolean get() = BuildConfig.UPDATE_URL.isNotBlank()

    /** Null = du har redan senaste versionen. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext null
        val o = JSONObject(Http.getString(BuildConfig.UPDATE_URL + "?t=" + System.currentTimeMillis()))
        val info = UpdateInfo(
            versionCode = o.optLong("versionCode"),
            versionName = o.optString("versionName"),
            apkUrl = o.optString("apk"),
            notes = o.optString("notes"),
        )
        if (info.apkUrl.isBlank() || info.versionCode <= BuildConfig.VERSION_CODE) null else info
    }

    /** Laddar ner APK-filen. [onProgress] får 0..1 (eller -1 om storleken är okänd). */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = apkDir(context).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "update-${info.versionCode}.apk")
        val request = Request.Builder().url(info.apkUrl).build()
        Http.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Kunde inte hämta uppdateringen (felkod ${resp.code}).")
            val body = resp.body ?: throw IOException("Tomt svar vid nedladdning.")
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - lastReport > 256 * 1024) {
                            lastReport = done
                            onProgress(if (total > 0) done.toFloat() / total else -1f)
                        }
                    }
                }
            }
        }
        onProgress(1f)
        file
    }

    /** Får appen installera uppdateringar? (Android 8+ kräver ett godkännande en gång.) */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Öppnar inställningen "Installera okända appar" för den här appen. False = TV:n saknar den sidan. */
    fun openInstallPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return true
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /** Visar Androids "Vill du installera?"-ruta för den nedladdade filen. */
    fun install(context: Context, apk: File) {
        val uri = if (Build.VERSION.SDK_INT >= 24) {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        } else {
            Uri.fromFile(apk)
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    // Android 6 kan inte läsa appens privata mapp, därför den externa där.
    private fun apkDir(context: Context): File =
        if (Build.VERSION.SDK_INT >= 24) File(context.cacheDir, "updates")
        else File(context.externalCacheDir ?: context.cacheDir, "updates")
}
