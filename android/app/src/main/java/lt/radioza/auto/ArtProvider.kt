package lt.radioza.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import lt.radioza.catalog.Station
import lt.radioza.ui.Covers

/**
 * Viršeliai Android Auto ir sistemos grotuvui (content://<paketas>.art/…): stoties logotipas arba sugeneruotas
 * viršelis. Tik skaitymas, tik vieši stočių logotipai ir pavadinimai.
 */
class ArtProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("tik skaitymas")
        val c = context ?: return null
        Covers.init(c)
        val p = uri.pathSegments
        val title = uri.getQueryParameter("n") ?: uri.getQueryParameter("t") ?: ""
        val country = uri.getQueryParameter("c") ?: ""
        val f = when (p.firstOrNull()) {
            "s" -> {
                val uuid = p.getOrNull(1) ?: return null
                val ws = Station(uuid, title, "", country, favicon = uri.getQueryParameter("f") ?: "")
                Covers.logoFile(ws) ?: Covers.artFile(title, country, null, title)
            }
            "a" -> Covers.artFile(title, country, uri.getQueryParameter("b"), uri.getQueryParameter("s") ?: title)
            else -> null
        } ?: throw java.io.FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/png"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
}
