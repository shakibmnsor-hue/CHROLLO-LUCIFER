package com.chrollo.lucifer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("chrollo_device", Context.MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var serverInput: EditText
    private lateinit var inviteInput: EditText
    private lateinit var connectButton: Button
    private lateinit var scanButton: Button
    private lateinit var requestsButton: Button

    private var deviceId: String
        get() = prefs.getString("device_id", "") ?: ""
        set(value) { prefs.edit().putString("device_id", value).apply() }
    private var deviceToken: String
        get() = prefs.getString("device_token", "") ?: ""
        set(value) { prefs.edit().putString("device_token", value).apply() }

    data class MediaItem(val id: String, val name: String, val mime: String, val size: Long, val uri: Uri)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 30, 24, 30)
            setBackgroundColor(0xFF101014.toInt())
        }
        scroll.addView(layout)
        setContentView(scroll)

        fun addText(text: String, size: Float, color: Int, centered: Boolean = false) {
            layout.addView(TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                if (centered) gravity = Gravity.CENTER
                setPadding(0, 8, 0, 12)
            }, matchWrap())
        }
        addText("🕷 CHROLLO LUCIFER", 25f, 0xFFE6E6EA.toInt(), true)
        addText("نقل الوسائط بموافقة صاحب الهاتف", 14f, 0xFFAAAAAF.toInt(), true)

        serverInput = EditText(this).apply {
            hint = "رابط الخادم https://..."
            setSingleLine(true)
            setTextColor(-1)
            setHintTextColor(0xFF888888.toInt())
        }
        layout.addView(serverInput, matchWrap())
        serverInput.setText(prefs.getString("server_url", ""))

        inviteInput = EditText(this).apply {
            hint = "رمز الدعوة"
            setSingleLine(true)
            setTextColor(-1)
            setHintTextColor(0xFF888888.toInt())
        }
        layout.addView(inviteInput, matchWrap())

        connectButton = button("ربط هذا الهاتف") { connectDevice() }
        layout.addView(connectButton, matchWrap())
        scanButton = button("تحديث قائمة الصور والفيديو") { scanAndSendMedia() }
        layout.addView(scanButton, matchWrap())
        requestsButton = button("فحص الطلبات") { fetchJobs() }
        layout.addView(requestsButton, matchWrap())

        addText(
            "لن تُرفع أي صورة أو فيديو تلقائياً. سيظهر طلب واضح لكل ملف، ويمكنك الموافقة أو الرفض.",
            13f, 0xFFB7B7BD.toInt()
        )
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFF77DDA0.toInt())
            setPadding(0, 12, 0, 12)
        }
        layout.addView(status, matchWrap())
        setStatus(if (deviceToken.isBlank()) "أدخل رابط الخادم ورمز الدعوة لربط هذا الهاتف." else "الهاتف مرتبط. اضغط فحص الطلبات عند رغبتك.")
        if (deviceToken.isNotBlank()) connectButton.text = "تحديث الاقتران"
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }
    private fun setStatus(s: String) { runOnUiThread { status.text = s } }
    private fun setBusy(b: Boolean) { runOnUiThread {
        connectButton.isEnabled = !b
        scanButton.isEnabled = !b
        requestsButton.isEnabled = !b
    } }
    private fun toast(s: String) { runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } }
    private fun baseUrl(): String {
        val s = serverInput.text.toString().trim().trimEnd('/')
        require(s.startsWith("https://")) { "استخدم رابط HTTPS للخادم." }
        return s
    }

    private fun connectDevice() {
        val url: String
        val invite = inviteInput.text.toString().trim()
        try {
            url = baseUrl()
            require(invite.isNotBlank()) { "أدخل رمز الدعوة لإتمام الاقتران." }
        } catch (e: Exception) { toast(e.message ?: "تحقق من البيانات"); return }
        prefs.edit().putString("server_url", url).apply()
        setBusy(true)
        setStatus("جارٍ ربط الهاتف...")
        worker.execute {
            try {
                val body = JSONObject().put("invite", invite).put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}")
                val result = JSONObject(request("POST", "$url/api/device/register", body.toString()))
                deviceId = result.getString("device_id")
                deviceToken = result.getString("device_token")
                runOnUiThread { inviteInput.text.clear() }
                setStatus("تم ربط الهاتف بنجاح. حدّث قائمة الوسائط ثم افحص الطلبات.")
            } catch (e: Exception) { setStatus("فشل الربط: ${e.message}") }
            finally { setBusy(false) }
        }
    }

    private fun hasAnyMediaPermission(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 ->
            checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED
        Build.VERSION.SDK_INT >= 33 ->
            checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        else -> checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private fun askMediaPermissions() {
        val p = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(p, 410)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 410) {
            if (hasAnyMediaPermission()) scanAndSendMedia() else toast("لم تمنح صلاحية الوصول إلى الوسائط.")
        }
    }

    private fun scanAndSendMedia() {
        if (deviceToken.isBlank()) { toast("اربط الهاتف أولاً."); return }
        if (!hasAnyMediaPermission()) { askMediaPermissions(); return }
        val url = try { baseUrl() } catch (e: Exception) { toast(e.message ?: "رابط غير صحيح"); return }
        setBusy(true)
        setStatus("جارٍ فحص الوسائط...")
        worker.execute {
            try {
                val items = readMedia()
                val array = JSONArray()
                items.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("mime", it.mime).put("size", it.size)) }
                request("POST", "$url/api/device/media", JSONObject().put("items", array).toString(), true)
                setStatus("تم إرسال قائمة ${items.size} ملفاً. لم يتم رفع أي ملف.")
            } catch (e: Exception) { setStatus("تعذر تحديث القائمة: ${e.message}") }
            finally { setBusy(false) }
        }
    }

    private fun readMedia(): List<MediaItem> {
        val all = ArrayList<MediaItem>()
        val oldPermission = Build.VERSION.SDK_INT < 33 &&
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        if (oldPermission || checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            (Build.VERSION.SDK_INT >= 34 && checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED)) {
            all.addAll(queryMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image"))
        }
        if (oldPermission || checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
            (Build.VERSION.SDK_INT >= 34 && checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED)) {
            all.addAll(queryMedia(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video"))
        }
        return all
    }

    private fun queryMedia(uri: Uri, kind: String): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE)
        val cursor: Cursor = contentResolver.query(uri, columns, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC") ?: return out
        cursor.use {
            val id = it.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val name = it.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mime = it.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val size = it.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            while (it.moveToNext()) {
                val n = it.getLong(id)
                out.add(MediaItem("$kind:$n", it.getString(name) ?: "media_$n", it.getString(mime) ?: "$kind/*",
                    it.getLong(size), ContentUris.withAppendedId(uri, n)))
            }
        }
        return out
    }

    private fun fetchJobs() {
        if (deviceToken.isBlank()) { toast("اربط الهاتف أولاً."); return }
        val url = try { baseUrl() } catch (e: Exception) { toast(e.message ?: "رابط غير صحيح"); return }
        setBusy(true)
        setStatus("جارٍ التحقق من الطلبات...")
        worker.execute {
            try {
                val jobs = JSONObject(request("GET", "$url/api/device/jobs", null, true)).optJSONArray("jobs") ?: JSONArray()
                if (jobs.length() == 0) setStatus("لا توجد طلبات نقل حالياً.")
                else {
                    setStatus("وصل ${jobs.length()} طلباً. راجع تفاصيل كل ملف.")
                    for (i in 0 until jobs.length()) {
                        val j = jobs.getJSONObject(i)
                        val jobId = j.getString("job_id")
                        val item = findMedia(j.getString("media_id"))
                        if (item == null) {
                            decline(url, jobId)
                            continue
                        }
                        if (askConsent(item)) {
                            try {
                                upload(url, jobId, item)
                                setStatus("اكتمل رفع الملف الموافق عليه: ${item.name}")
                            } catch (e: Exception) { setStatus("فشل رفع ${item.name}: ${e.message}") }
                        } else {
                            decline(url, jobId)
                            setStatus("رفضت طلب نقل: ${item.name}")
                        }
                    }
                }
            } catch (e: Exception) { setStatus("تعذر جلب الطلبات: ${e.message}") }
            finally { setBusy(false) }
        }
    }

    private fun findMedia(mediaId: String): MediaItem? {
        val p = mediaId.split(":", limit = 2)
        if (p.size != 2) return null
        val n = p[1].toLongOrNull() ?: return null
        val collection = when (p[0]) {
            "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> return null
        }
        val uri = ContentUris.withAppendedId(collection, n)
        val c = contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE), null, null, null) ?: return null
        c.use {
            if (!it.moveToFirst()) return null
            return MediaItem(mediaId, it.getString(0) ?: "media_$n", it.getString(1) ?: "application/octet-stream", it.getLong(2), uri)
        }
    }

    private fun askConsent(item: MediaItem): Boolean {
        val latch = CountDownLatch(1)
        var approved = false
        runOnUiThread {
            AlertDialog.Builder(this)
                .setTitle("طلب نقل ملف")
                .setMessage("الاسم: ${item.name}\nالنوع: ${item.mime}\nالحجم: ${sizeText(item.size)}\n\nلن يُرسل الملف إلا بعد موافقتك.")
                .setCancelable(false)
                .setPositiveButton("موافقة") { _, _ -> approved = true; latch.countDown() }
                .setNegativeButton("رفض") { _, _ -> approved = false; latch.countDown() }
                .show()
        }
        latch.await()
        return approved
    }

    private fun sizeText(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0)
        n < 1024L * 1024L * 1024L -> "%.1f MB".format(n / (1024.0 * 1024.0))
        else -> "%.2f GB".format(n / (1024.0 * 1024.0 * 1024.0))
    }

    private fun decline(url: String, id: String) {
        request("POST", "$url/api/device/decline/$id", "{}", true)
    }

    private fun upload(url: String, jobId: String, item: MediaItem) {
        val boundary = "----CHROLLO${System.currentTimeMillis()}"
        val conn = URL("$url/api/device/upload/$jobId").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 20000
        conn.readTimeout = 120000
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer $deviceToken")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        conn.setChunkedStreamingMode(64 * 1024)
        val safeName = item.name.replace("\"", "_").replace("\r", "_").replace("\n", "_")
        try {
            BufferedOutputStream(conn.outputStream).use { out ->
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"media_id\"\r\n\r\n${item.id}\r\n".toByteArray(Charsets.UTF_8))
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\nContent-Type: ${item.mime}\r\n\r\n".toByteArray(Charsets.UTF_8))
                val input = contentResolver.openInputStream(item.uri) ?: throw IOException("تعذرت قراءة الملف")
                BufferedInputStream(input).use { src ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = src.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                    }
                }
                out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IOException("HTTP $code: $text")
        } finally { conn.disconnect() }
    }

    private fun request(method: String, endpoint: String, body: String?, auth: Boolean = false): String {
        val c = URL(endpoint).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20000
        c.readTimeout = 30000
        c.setRequestProperty("Accept", "application/json")
        if (auth) c.setRequestProperty("Authorization", "Bearer $deviceToken")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IOException("HTTP $code: $response")
            return response
        } finally { c.disconnect() }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
