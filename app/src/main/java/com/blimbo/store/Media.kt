package com.blimbo.store

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import android.util.Base64
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val CHUNK = 700_000

fun fileSizeOf(ctx: Context, uri: Uri): Long = try {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cur ->
        if (cur.moveToFirst()) cur.getLong(0) else -1L
    } ?: -1L
} catch (e: Exception) { -1L }

fun fileNameOf(ctx: Context, uri: Uri): String = try {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
        if (cur.moveToFirst()) (cur.getString(0) ?: "") else ""
    } ?: ""
} catch (e: Exception) { "" }

suspend fun <T> withRetry(times: Int = 5, block: suspend () -> T): T {
    var last: Exception? = null
    for (attempt in 1..times) {
        try {
            return kotlinx.coroutines.withTimeout(45000L) { block() }
        } catch (e: Exception) {
            if (e is com.google.firebase.firestore.FirebaseFirestoreException &&
                e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            last = e
            kotlinx.coroutines.delay(1500L * attempt)
        }
    }
    throw last ?: Exception("خطأ")
}

fun partId(i: Int): String = i.toString().padStart(5, '0')

/** Uploads a file as numbered parts (each under the 1 MB document limit). Returns the number of parts. */
suspend fun uploadParts(ctx: Context, uri: Uri, parts: CollectionReference, onProgress: (Float) -> Unit): Int {
    val total = fileSizeOf(ctx, uri).coerceAtLeast(1L)
    val input = ctx.contentResolver.openInputStream(uri) ?: throw Exception("تعذر فتح الملف")
    var index = 0
    var sent = 0L
    try {
        while (true) {
            val buf = ByteArray(CHUNK)
            var filled = 0
            while (filled < CHUNK) {
                val n = withContext(Dispatchers.IO) { input.read(buf, filled, CHUNK - filled) }
                if (n < 0) break
                filled += n
            }
            if (filled == 0) break
            val data = if (filled == CHUNK) buf else buf.copyOf(filled)
            withRetry { parts.document(partId(index)).set(mapOf("data" to Blob.fromBytes(data))).await() }
            index++
            sent += filled
            onProgress((sent.toFloat() / total).coerceAtMost(1f))
            if (filled < CHUNK) break
        }
    } finally {
        input.close()
    }
    return index
}

suspend fun downloadParts(parts: CollectionReference, count: Int, out: File, onProgress: (Float) -> Unit) {
    out.parentFile?.mkdirs()
    val o = out.outputStream()
    try {
        for (i in 0 until count) {
            val snap = withRetry { parts.document(partId(i)).get(com.google.firebase.firestore.Source.SERVER).await() }
            val blob = snap.getBlob("data") ?: throw Exception("جزء ناقص رقم $i")
            val bytes = blob.toBytes()
            withContext(Dispatchers.IO) { o.write(bytes) }
            onProgress((i + 1).toFloat() / count)
        }
    } finally {
        o.close()
    }
}

suspend fun deleteParts(parts: CollectionReference, count: Int) {
    for (i in 0 until count) {
        try { parts.document(partId(i)).delete().await() } catch (e: Exception) { }
    }
}

@Composable
fun AdVideoDialog(ad: Ad, db: FirebaseFirestore, onOpenLink: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember(ad.id) { mutableStateOf(ad.videoUrl) }
    var progress by remember(ad.id) { mutableStateOf(0f) }
    var failed by remember(ad.id) { mutableStateOf("") }
    LaunchedEffect(ad.id) {
        if (url.isBlank() && ad.videoParts > 0L) {
            try {
                val f = File(ctx.cacheDir, "adv_${ad.id}_${ad.videoParts}.mp4")
                if (!f.exists() || f.length() == 0L) {
                    val tmp = File(ctx.cacheDir, "adv_${ad.id}.tmp")
                    restDownloadParts("ads/${ad.id}/parts", ad.videoParts.toInt(), tmp, null) { progress = it }
                    tmp.renameTo(f)
                }
                url = Uri.fromFile(f).toString()
            } catch (e: Exception) { failed = e.message ?: "خطأ" }
        }
    }
    if (url.isNotBlank()) {
        VideoDialog(url, ad.linkUrl, onOpenLink, onClose)
    } else {
        Dialog(onDismissRequest = onClose) {
            Surface(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (failed.isBlank()) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("جاري تحميل الفيديو ${(progress * 100).toInt()}%")
                    } else {
                        Text("تعذر التحميل: $failed")
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Firestore over plain HTTPS (REST)
// Ordinary HTTPS requests keep working on networks where the long-lived Firestore stream drops.

suspend fun restToken(): String {
    val u = FirebaseAuth.getInstance().currentUser ?: throw Exception("سجّل الدخول أولًا")
    return u.getIdToken(false).await().token ?: throw Exception("تعذر التحقق من الحساب")
}

private fun restBase(): String {
    val pid = FirebaseApp.getInstance().options.projectId
    return "https://firestore.googleapis.com/v1/projects/$pid/databases/default/documents"
}

private fun errorText(conn: HttpURLConnection): String =
    try { conn.errorStream?.bufferedReader()?.readText()?.take(300) ?: "" } catch (e: Exception) { "" }

fun restGet(path: String, token: String?): JSONObject {
    val conn = URL("${restBase()}/$path").openConnection() as HttpURLConnection
    conn.connectTimeout = 15000
    conn.readTimeout = 40000
    if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
    val code = conn.responseCode
    if (code !in 200..299) throw Exception("HTTP $code ${errorText(conn)}")
    return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
}

private fun restSend(method: String, url: String, token: String, body: String?): Pair<Int, String> {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.requestMethod = method
    conn.connectTimeout = 15000
    conn.readTimeout = 60000
    conn.setRequestProperty("Authorization", "Bearer $token")
    if (body != null) {
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(body.toByteArray()) }
    }
    val code = conn.responseCode
    var err = ""
    if (code in 200..299) {
        try { conn.inputStream.close() } catch (e: Exception) { }
    } else {
        err = errorText(conn)
        if (code != 409 && code != 404) throw Exception("HTTP $code $err")
    }
    return Pair(code, err)
}

/** Creates the document, replacing it if it already exists. */
fun restCreateOrReplace(collection: String, id: String, fields: JSONObject, token: String) {
    val body = JSONObject().put("fields", fields).toString()
    val createUrl = "${restBase()}/$collection?documentId=$id"
    var r = restSend("POST", createUrl, token, body)
    if (r.first == 409) {
        restSend("DELETE", "${restBase()}/$collection/$id", token, null)
        r = restSend("POST", createUrl, token, body)
    }
    if (r.first !in 200..299) throw Exception("[$collection/$id] HTTP ${r.first} ${r.second}")
}

private fun partFields(data: ByteArray): JSONObject =
    JSONObject().put("data", JSONObject().put("bytesValue", Base64.encodeToString(data, Base64.NO_WRAP)))

/** Saves the files/main document that tells the app how many parts the APK has. */
suspend fun restSaveFilesMain(appId: String, parts: Int, url: String = "") {
    restSetDoc("apps/$appId/files", "main", mapOf("apkParts" to parts.toLong(), "apkUrl" to url))
}

/** Uploads a file as numbered parts, 4 at a time. Returns the number of parts. */
suspend fun restUploadParts(ctx: Context, uri: Uri, collection: String, onProgress: (Float) -> Unit): Int {
    val total = fileSizeOf(ctx, uri).coerceAtLeast(1L)
    val token = restToken()
    val input = ctx.contentResolver.openInputStream(uri) ?: throw Exception("تعذر فتح الملف")
    val sem = Semaphore(4)
    val sent = java.util.concurrent.atomic.AtomicLong(0L)
    var index = 0
    try {
        coroutineScope {
            val jobs = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
            while (true) {
                val buf = ByteArray(CHUNK)
                var filled = 0
                while (filled < CHUNK) {
                    val n = withContext(Dispatchers.IO) { input.read(buf, filled, CHUNK - filled) }
                    if (n < 0) break
                    filled += n
                }
                if (filled == 0) break
                val data = if (filled == CHUNK) buf else buf.copyOf(filled)
                val i = index
                index++
                sem.acquire()
                jobs.add(async(Dispatchers.IO) {
                    try {
                        withRetry { withContext(Dispatchers.IO) { restCreateOrReplace(collection, partId(i), partFields(data), token) } }
                        onProgress(sent.addAndGet(data.size.toLong()).toFloat() / total)
                    } finally {
                        sem.release()
                    }
                })
                if (filled < CHUNK) break
            }
            jobs.awaitAll()
        }
    } finally {
        input.close()
    }
    return index
}

/** Downloads all parts in parallel (6 at a time) straight into the output file. */
suspend fun restDownloadParts(collection: String, count: Int, out: File, token: String?, onProgress: (Float) -> Unit) {
    out.parentFile?.mkdirs()
    if (out.exists()) out.delete()
    val raf = java.io.RandomAccessFile(out, "rw")
    val done = java.util.concurrent.atomic.AtomicInteger(0)
    val sem = Semaphore(6)
    try {
        coroutineScope {
            (0 until count).map { i ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val bytes = withRetry {
                            withContext(Dispatchers.IO) {
                                val j = restGet("$collection/${partId(i)}", token)
                                Base64.decode(j.getJSONObject("fields").getJSONObject("data").getString("bytesValue"), Base64.DEFAULT)
                            }
                        }
                        synchronized(raf) {
                            raf.seek(i.toLong() * CHUNK)
                            raf.write(bytes)
                        }
                        onProgress(done.incrementAndGet().toFloat() / count)
                    }
                }
            }.awaitAll()
        }
    } finally {
        raf.close()
    }
}


/** Creates the document (POST with documentId); if it already exists, updates its fields (PATCH with mask). */
suspend fun restSetDoc(collection: String, id: String, data: Map<String, Any?>) {
    val token = restToken()
    val fields = JSONObject()
    for ((k, v) in data) {
        fields.put(k, when (v) {
            is Long -> JSONObject().put("integerValue", v.toString())
            is Int -> JSONObject().put("integerValue", v.toString())
            is Boolean -> JSONObject().put("booleanValue", v)
            else -> JSONObject().put("stringValue", v?.toString() ?: "")
        })
    }
    val body = JSONObject().put("fields", fields).toString()
    withRetry(times = 2) {
        withContext(Dispatchers.IO) {
            var r = restSend("POST", "${restBase()}/$collection?documentId=$id", token, body)
            if (r.first == 409) {
                val mask = data.keys.joinToString("&") { "updateMask.fieldPaths=" + java.net.URLEncoder.encode(it, "UTF-8") }
                r = restSend("PATCH", "${restBase()}/$collection/$id?$mask&currentDocument.exists=true", token, body)
            }
            if (r.first !in 200..299) throw Exception("[حفظ $collection/$id] HTTP ${r.first} ${r.second}")
        }
    }
}

/** Checks that the direct link really serves a file and returns its size in bytes. */
fun probeLink(pageUrl: String): Long {
    val url = resolveDirectLink(pageUrl)
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 20000
    conn.readTimeout = 30000
    conn.instanceFollowRedirects = true
    conn.setRequestProperty("Range", "bytes=0-0")
    try {
        val code = conn.responseCode
        if (code !in 200..299) throw Exception("الرابط ما يشتغل (HTTP $code). تأكد إنه رابط الملف المباشر")
        val ct = (conn.contentType ?: "").lowercase()
        if (ct.startsWith("text/html")) throw Exception("هذا رابط صفحة وليس ملف. استخدم رابط الملف المباشر")
        val range = conn.getHeaderField("Content-Range")
        val total = range?.substringAfter("/", "")?.toLongOrNull() ?: conn.contentLengthLong
        return if (total > 1L) total else 0L
    } finally {
        try { conn.disconnect() } catch (e: Exception) { }
    }
}


/** If the link is a MediaFire page, opens it in the background and returns the real file link. Other links are returned as they are. */
fun resolveDirectLink(url: String): String {
    val host = try { URL(url).host.lowercase() } catch (e: Exception) { return url }
    if (!host.endsWith("mediafire.com") || host.startsWith("download")) return url
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 20000
    conn.readTimeout = 30000
    conn.instanceFollowRedirects = true
    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
    conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
    val html = try {
        if (conn.responseCode !in 200..299) throw Exception("تعذر فتح صفحة MediaFire (HTTP ${conn.responseCode})")
        conn.inputStream.bufferedReader().use { it.readText() }
    } finally {
        try { conn.disconnect() } catch (e: Exception) { }
    }
    Regex("data-scrambled-url=\"([^\"]+)\"").find(html)?.let {
        val d = try { String(Base64.decode(it.groupValues[1], Base64.DEFAULT)).trim() } catch (e: Exception) { "" }
        if (d.startsWith("http")) return d
    }
    Regex("href=\"(https?://download[^\"]+)\"").find(html)?.let {
        return it.groupValues[1].replace("&amp;", "&")
    }
    Regex("(https?://download[0-9a-z-]*\\.mediafire\\.com/[^\"'\\s<>]+)").find(html)?.let {
        return it.groupValues[1].replace("&amp;", "&")
    }
    throw Exception("ما قدرت أستخرج رابط التحميل من صفحة MediaFire. تأكد إن الملف موجود وغير محذوف")
}
