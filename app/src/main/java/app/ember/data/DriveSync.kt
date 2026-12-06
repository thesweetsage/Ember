package app.ember.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Keeps Ember the same on her phone and tablet through one zip file in Google Drive.
 * Opening Ember loads the Drive copy if it's newer; leaving Ember saves to it if anything changed. Newest copy wins.
 */
object DriveSync {
    private const val URI = "sync_uri"
    private const val SYNCED_AT = "sync_at"
    private const val DEVICE = "sync_device"

    var status by mutableStateOf<String?>(null)
    /** API keys from the last Drive copy read (she asked for them to travel with the sync file). */
    private var lastKeys: JSONObject? = null
    private val lock = Any()

    val uri: Uri? get() = Store.localPref(URI)?.let { Uri.parse(it) }
    val on: Boolean get() = uri != null

    private val syncedAt: Long get() = Store.localPref(SYNCED_AT)?.toLongOrNull() ?: 0L
    private val device: String
        get() = Store.localPref(DEVICE) ?: UUID.randomUUID().toString().also { Store.setLocalPref(DEVICE, it) }

    fun connect(context: Context, picked: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        Store.setLocalPref(URI, picked.toString())
        Store.setLocalPref(SYNCED_AT, null)
    }

    fun disconnect(context: Context) {
        uri?.let { u -> runCatching { context.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        Store.setLocalPref(URI, null)
        Store.setLocalPref(SYNCED_AT, null)
        status = null
    }

    /** When the Drive copy was saved, and by which device (null if the file is empty or not a sync file). */
    private fun remoteStamp(context: Context, u: Uri): Pair<Long, String>? =
        context.contentResolver.openInputStream(u)?.use { input ->
            ZipInputStream(input).use { zip ->
                val e = zip.nextEntry ?: return null
                if (e.name != "sync.json") return null
                val o = JSONObject(zip.readBytes().decodeToString())
                lastKeys = o.optJSONObject("keys")
                o.optLong("savedAt") to o.optString("device")
            }
        }

    /**
     * Loads the Drive copy if it's newer than everything on this device. Returns true if it replaced the data here
     * (the app should then restart its screens). Call off the main thread.
     */
    fun pull(context: Context, force: Boolean = false): Boolean = synchronized(lock) {
        val u = uri ?: return false
        if (app.ember.work.Generation.running.isNotEmpty()) return false
        return try {
            val (savedAt, from) = remoteStamp(context, u) ?: return false.also { status = "Drive copy is empty; it will be filled when you leave Ember." }
            val local = maxOf(Store.lastLocalChange(), syncedAt)
            if (!force && (from == device || savedAt <= local)) { status = "Up to date."; return false }
            val keys = lastKeys
            Store.importFrom(context, u)
            keys?.let { k ->
                k.optString("api").takeIf { it.isNotBlank() }?.let { Store.setApiKey(it) }
                k.optString("backup").takeIf { it.isNotBlank() }?.let { Store.setBackupKey(it) }
                k.optString("voice").takeIf { it.isNotBlank() }?.let { Store.setVoiceKey(it) }
            }
            Store.setLocalPref(SYNCED_AT, System.currentTimeMillis().toString())
            status = "Loaded the newest copy from Drive."
            true
        } catch (e: Exception) {
            status = "Couldn't read the Drive copy: ${e.message}"
            false
        }
    }

    /** Saves everything to Drive if anything changed here since the last sync. Call off the main thread. */
    fun push(context: Context, force: Boolean = false) = synchronized(lock) {
        val u = uri ?: return
        try {
            if (!force && Store.lastLocalChange() <= syncedAt) return
            val now = System.currentTimeMillis()
            Store.exportTo(context, u, "sync.json" to JSONObject().put("savedAt", now).put("device", device)
                .put("keys", JSONObject().put("api", Store.apiKey()).put("backup", Store.backupKey()).put("voice", Store.voiceKey())).toString())
            Store.setLocalPref(SYNCED_AT, now.toString())
            status = "Saved to Drive."
        } catch (e: Exception) {
            status = "Couldn't save to Drive: ${e.message}"
        }
    }
}
