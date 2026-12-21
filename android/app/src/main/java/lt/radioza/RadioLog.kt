package lt.radioza

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Žurnalas: logcat (tag „AZRadio“, Log.i – R8 neišmeta) + failas
 * /sdcard/Android/data/<paketas>/files/radio.log (adb pull po bandymo) + paskutinės eilutės UI.
 */
object RadioLog {
    private const val TAG = "AZRadio"
    private const val MAX_BYTES = 2_000_000L
    private var file: File? = null
    private val recent = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun init(c: Context) {
        file = File(c.getExternalFilesDir(null), "radio.log").also {
            if (it.length() > MAX_BYTES) it.renameTo(File(it.parentFile, "radio.log.1"))
        }
    }

    @Synchronized
    fun i(scope: String, msg: String) {
        val line = "${fmt.format(Date())} [$scope] $msg"
        Log.i(TAG, "[$scope] $msg")
        recent.addLast(line)
        while (recent.size > 200) recent.removeFirst()
        try {
            file?.appendText(line + "\n")
        } catch (_: Exception) {
        }
    }

    fun e(scope: String, msg: String, t: Throwable? = null) =
        i(scope, "KLAIDA $msg" + (t?.let { ": ${it.javaClass.simpleName} ${it.message}" } ?: ""))

    @Synchronized
    fun tail(n: Int): List<String> = recent.toList().takeLast(n)
}
