package com.blimbo.store

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun sizeText(b: Long): String =
    if (b <= 0L) "—" else if (b >= 1048576L) String.format(Locale.US, "%.1f MB", b / 1048576.0) else "${b / 1024} KB"

fun dateText(ms: Long): String =
    if (ms <= 0L) "—" else SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

@Composable
fun StatBox(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Stars(rating: Int, size: Dp, onPick: ((Int) -> Unit)?) {
    Row {
        for (i in 1..5) {
            val m = if (onPick != null) Modifier.size(size).clickable { onPick(i) } else Modifier.size(size)
            Icon(
                Icons.Filled.Star, contentDescription = null,
                tint = if (i <= rating) Color(0xFFFFB300) else Color(0xFF666666), modifier = m
            )
        }
    }
}

@Composable
fun ReviewsSection(c: Ctx, app: AppItem, onStats: (Double, Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var reviews by remember { mutableStateOf<List<DocumentSnapshot>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var myRating by remember { mutableIntStateOf(0) }
    var myText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(app.id, tick, c.user?.uid) {
        reviews = try {
            withRetry { c.db.collection("apps").document(app.id).collection("reviews").get().await().documents }
                .sortedByDescending { it.getLong("createdAt") ?: 0L }
        } catch (e: Exception) { emptyList() }
        val rs = reviews.map { (it.getLong("rating") ?: 0L).toInt() }.filter { it in 1..5 }
        onStats(if (rs.isEmpty()) 0.0 else rs.sum().toDouble() / rs.size, rs.size)
        val mine = reviews.firstOrNull { it.id == c.uid }
        if (mine != null && myRating == 0) {
            myRating = (mine.getLong("rating") ?: 0L).toInt()
            myText = mine.getString("text") ?: ""
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("التقييمات والمراجعات")
        if (c.user == null) {
            Text("سجّل الدخول لإضافة تقييمك.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("تقييمك")
            Stars(myRating, 34.dp) { myRating = it }
            Field("اكتب مراجعتك (اختياري)", myText, { myText = it }, lines = 3)
            Button(
                enabled = !busy && myRating > 0,
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            c.db.collection("apps").document(app.id).collection("reviews").document(c.uid!!).set(
                                mapOf(
                                    "userUid" to c.uid!!, "userName" to c.userName, "rating" to myRating.toLong(),
                                    "text" to myText.trim().take(500), "createdAt" to System.currentTimeMillis()
                                )
                            ).await()
                            c.toast("تم نشر تقييمك")
                            tick++
                        } catch (e: Exception) { c.toast("تعذر النشر: ${e.message}") }
                        busy = false
                    }
                }
            ) { Text("نشر التقييم") }
        }
        if (reviews.isEmpty()) Text("لا توجد تقييمات بعد.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        reviews.forEach { r ->
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.getString("userName") ?: "", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Stars((r.getLong("rating") ?: 0L).toInt(), 14.dp, null)
                    }
                    val t = r.getString("text") ?: ""
                    if (t.isNotBlank()) Text(t, fontSize = 14.sp)
                    Text(dateText(r.getLong("createdAt") ?: 0L), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun ProfileDialog(c: Ctx, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(c.userName) }
    var photo by remember { mutableStateOf(c.userPhoto) }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val d = imageToDataUri(ctx, uri)
            if (d != null) { photo = d } else { c.toast("تعذر قراءة الصورة") }
        }
    }
    AlertDialog(
        onDismissRequest = { onClose() },
        title = { Text("الاسم والصورة") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(photo, 96.dp)
                OutlinedButton(onClick = { pick.launch("image/*") }, enabled = !busy) { Text("تغيير الصورة") }
                Field("الاسم", name, { name = it.take(40) })
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    if (name.isBlank()) { c.toast("اكتب اسمك"); return@TextButton }
                    scope.launch {
                        busy = true
                        try {
                            c.saveProfile(name.trim(), photo)
                            c.toast("تم الحفظ")
                            onClose()
                        } catch (e: Exception) {
                            c.toast("الحفظ بطيء أو لا يوجد اتصال، راح يكتمل لما يرجع النت")
                            onClose()
                        }
                        busy = false
                    }
                }
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("إلغاء") } }
    )
}
