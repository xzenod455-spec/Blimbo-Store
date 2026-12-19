@file:OptIn(ExperimentalMaterial3Api::class)

package com.blimbo.store

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private val tabNames = listOf("المراجعة", "الإعلانات", "الدفع", "الطلبات", "السحب", "الأدمنية", "الإعدادات")

@Composable
fun OwnerScreen(c: Ctx) {
    var tab by remember { mutableIntStateOf(0) }
    Page("لوحة المالك", { c.pop() }) { pad ->
        Column(Modifier.padding(pad)) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = MaterialTheme.colorScheme.background) {
                tabNames.forEachIndexed { i, n -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(n) }) }
            }
            when (tab) {
                0 -> ReviewTab(c)
                1 -> AdsTab(c)
                2 -> PayTab(c)
                3 -> OrdersTab(c)
                4 -> WithdrawTab(c)
                5 -> AdminsTab(c)
                else -> CfgTab(c)
            }
        }
    }
}

@Composable
private fun Card2(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

// ------------------------------------------------------------ Review
@Composable
private fun ReviewTab(c: Ctx) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<AppItem>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var noteFor by remember { mutableStateOf<Pair<AppItem, String>?>(null) }
    var note by remember { mutableStateOf("") }
    var apkLinks by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(tick) {
        list = try {
            c.db.collection("apps").get().await().documents.map { it.toApp() }
                .sortedWith(compareBy<AppItem> { if (it.status == "pending") 0 else 1 }.thenByDescending { it.createdAt })
        } catch (e: Exception) { c.toast("${e.message}"); emptyList() }
    }

    fun setStatus(a: AppItem, st: String, n: String) {
        scope.launch {
            try { c.db.collection("apps").document(a.id).update(mapOf("status" to st, "note" to n)).await(); tick++ }
            catch (e: Exception) { c.toast("${e.message}") }
        }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (list.isEmpty()) item { Text("لا توجد تطبيقات.") }
        items(list, key = { it.id }) { a ->
            Card2 {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(a.iconUrl, 44.dp); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, fontWeight = FontWeight.Bold)
                        Text("${a.developerName} • ${if (a.price == 0L) "مجاني" else a.price.money(c.cfg.currency)}", fontSize = 12.sp)
                    }
                    Pill(statusAr(a.status), statusColor(a.status))
                }
                Text(a.description, fontSize = 13.sp, maxLines = 4)
                apkLinks[a.id]?.let { Text("APK: $it", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        scope.launch {
                            val u = try {
                                val fd = c.db.collection("apps").document(a.id).collection("files").document("main").get().await()
                                val np = fd.getLong("apkParts") ?: 0L
                                if (np > 0L) "ملف مرفوع (${np} جزء)" else (fd.getString("apkUrl") ?: "")
                            } catch (e: Exception) { "" }
                            apkLinks = apkLinks + (a.id to u)
                        }
                    }) { Text("ملف APK") }
                    if (a.status != "approved") TextButton(onClick = { setStatus(a, "approved", "") }) { Text("قبول") }
                    TextButton(onClick = { noteFor = a to "changes"; note = "" }) { Text("طلب تعديل") }
                    TextButton(onClick = { noteFor = a to "rejected"; note = "" }) { Text("رفض") }
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                val fd = try { c.db.collection("apps").document(a.id).collection("files").document("main").get().await() } catch (e: Exception) { null }
                                val np = fd?.getLong("apkParts") ?: 0L
                                if (np > 0L) deleteParts(c.db.collection("apps").document(a.id).collection("apkParts"), np.toInt())
                                c.db.collection("apps").document(a.id).collection("files").document("main").delete().await()
                                c.db.collection("apps").document(a.id).delete().await(); tick++
                            } catch (e: Exception) { c.toast("${e.message}") }
                        }
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }

    noteFor?.let { (a, st) ->
        AlertDialog(
            onDismissRequest = { noteFor = null },
            title = { Text(if (st == "changes") "ملاحظة التعديل" else "سبب الرفض") },
            text = { Field("الملاحظة للمطور", note, { note = it }, lines = 3) },
            confirmButton = { Button(onClick = { setStatus(a, st, note.trim()); noteFor = null }) { Text("إرسال") } },
            dismissButton = { TextButton(onClick = { noteFor = null }) { Text("إلغاء") } }
        )
    }
}

// ------------------------------------------------------------ Ads
@Composable
private fun AdsTab(c: Ctx) {
    val scope = rememberCoroutineScope()
    var docs by remember { mutableStateOf<List<DocumentSnapshot>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var img by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var dur by remember { mutableStateOf("5") }
    var days by remember { mutableStateOf("0") }
    var videoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var videoName by remember { mutableStateOf("") }
    var busyAd by remember { mutableStateOf(false) }
    var prog by remember { mutableStateOf(-1f) }
    val actx = LocalContext.current
    val pickAd = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val d = adImageToDataUri(actx, uri)
            if (d != null) { img = d } else { c.toast("تعذر قراءة الصورة") }
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val sz = fileSizeOf(actx, uri)
            if (sz > 20L * 1024 * 1024) {
                c.toast("الفيديو أكبر من 20 ميغا")
            } else {
                videoUri = uri
                videoName = fileNameOf(actx, uri)
            }
        }
    }
    LaunchedEffect(tick) { docs = try { c.db.collection("ads").get().await().documents } catch (e: Exception) { emptyList() } }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card2 {
                Text("إعلان جديد", fontWeight = FontWeight.Bold)
                if (img.isNotBlank()) {
                    AdImage(img, Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)))
                }
                OutlinedButton(onClick = { pickAd.launch("image/*") }, enabled = !busyAd) { Text(if (img.isBlank()) "اختيار صورة الإعلان" else "تغيير الصورة") }
                OutlinedButton(onClick = { pickVideo.launch("video/*") }, enabled = !busyAd) {
                    Text(if (videoUri == null) "إضافة فيديو (اختياري)" else "الفيديو: $videoName")
                }
                if (videoUri != null) TextButton(onClick = { videoUri = null; videoName = "" }, enabled = !busyAd) { Text("إزالة الفيديو") }
                Field("رابط الإعلان عند الضغط", link, { link = it })
                Field("مدة الظهور بالثواني", dur, { dur = it.filter { ch -> ch.isDigit() } }, number = true)
                Field("ينتهي بعد كم يوم (0 = بدون انتهاء)", days, { days = it.filter { ch -> ch.isDigit() } }, number = true)
                if (prog >= 0f) Text("جاري رفع الفيديو ${(prog * 100).toInt()}%")
                Button(enabled = !busyAd, onClick = {
                    if (img.isBlank()) { c.toast("اختر صورة للإعلان أولًا"); return@Button }
                    scope.launch {
                        busyAd = true
                        try {
                            val d = days.toLongOrNull() ?: 0L
                            val vu = videoUri
                            val ref = c.db.collection("ads").document()
                            ref.set(
                                mapOf(
                                    "imageUrl" to img, "videoUrl" to "", "videoParts" to 0L, "linkUrl" to link.trim(),
                                    "durationSec" to (dur.toLongOrNull() ?: 5L),
                                    "expiresAt" to (if (d > 0) System.currentTimeMillis() + d * 86_400_000L else 0L),
                                    "active" to (vu == null), "order" to System.currentTimeMillis()
                                )
                            ).let { tk -> kotlinx.coroutines.withTimeout(30000L) { tk.await() } }
                            if (vu != null) {
                                prog = 0f
                                val n = restUploadParts(actx, vu, "ads/${ref.id}/parts") { p -> prog = p }
                                ref.update(mapOf("videoParts" to n.toLong(), "active" to true)).await()
                            }
                            img = ""; link = ""; videoUri = null; videoName = ""; tick++
                        } catch (e: Exception) { c.toast("${e.message}") }
                        prog = -1f
                        busyAd = false
                    }
                }) { Text("إضافة") }
            }
        }
        items(docs, key = { it.id }) { d ->
            val ad = d.toAd()
            Card2 {
                AdImage(ad.imageUrl, Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(10.dp)))
                if (ad.videoParts > 0L || ad.videoUrl.isNotBlank()) Text("فيديو مرفق", fontSize = 12.sp)
                Text("رابط: ${ad.linkUrl} • ${ad.durationSec} ثانية", fontSize = 12.sp)
                if (ad.expiresAt > 0) Text("ينتهي: " + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(ad.expiresAt)), fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("فعّال"); Spacer(Modifier.width(8.dp))
                    Switch(checked = ad.active, onCheckedChange = { v ->
                        scope.launch { try { c.db.collection("ads").document(ad.id).update("active", v).await(); tick++ } catch (e: Exception) { } }
                    })
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                if (ad.videoParts > 0L) deleteParts(c.db.collection("ads").document(ad.id).collection("parts"), ad.videoParts.toInt())
                                c.db.collection("ads").document(ad.id).delete().await(); tick++
                            } catch (e: Exception) { }
                        }
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

// ------------------------------------------------------------ Payment methods
@Composable
private fun PayTab(c: Ctx) {
    val scope = rememberCoroutineScope()
    var docs by remember { mutableStateOf<List<PayMethod>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var ins by remember { mutableStateOf("") }
    LaunchedEffect(tick) { docs = try { c.db.collection("paymentMethods").get().await().documents.map { it.toPay() } } catch (e: Exception) { emptyList() } }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card2 {
                Text("طريقة دفع جديدة", fontWeight = FontWeight.Bold)
                Field("الاسم (مثل زين كاش)", name, { name = it })
                Field("التعليمات (رقم المحفظة أو الحساب اللي يحوّلون عليه)", ins, { ins = it }, lines = 3)
                Button(onClick = {
                    if (name.isBlank()) return@Button
                    scope.launch {
                        try { c.db.collection("paymentMethods").add(mapOf("name" to name.trim(), "instructions" to ins.trim(), "enabled" to true)).await(); name = ""; ins = ""; tick++ }
                        catch (e: Exception) { c.toast("${e.message}") }
                    }
                }) { Text("إضافة") }
            }
        }
        items(docs, key = { it.id }) { m ->
            Card2 {
                Text(m.name, fontWeight = FontWeight.Bold)
                Text(m.instructions, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("مفعّلة"); Spacer(Modifier.width(8.dp))
                    Switch(checked = m.enabled, onCheckedChange = { v ->
                        scope.launch { try { c.db.collection("paymentMethods").document(m.id).update("enabled", v).await(); tick++ } catch (e: Exception) { } }
                    })
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        scope.launch { try { c.db.collection("paymentMethods").document(m.id).delete().await(); tick++ } catch (e: Exception) { } }
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

// ------------------------------------------------------------ Orders
@Composable
private fun OrdersTab(c: Ctx) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Order>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        list = try {
            c.db.collection("orders").get().await().documents.map { it.toOrder() }
                .sortedWith(compareBy<Order> { if (it.status == "pending") 0 else 1 }.thenByDescending { it.createdAt })
        } catch (e: Exception) { c.toast("${e.message}"); emptyList() }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("نسبتك الحالية: ${c.cfg.commission}% (تغيّرها من تبويب الإعدادات)", fontSize = 12.sp) }
        if (list.isEmpty()) item { Text("لا توجد طلبات.") }
        items(list, key = { it.id }) { o ->
            Card2 {
                Row {
                    Text(o.appName, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Pill(statusAr(o.status), statusColor(o.status))
                }
                Text("${o.userName} • ${o.price.money(c.cfg.currency)} • ${o.method}", fontSize = 13.sp)
                Text("رقم الحوالة: ${o.reference}", fontSize = 13.sp)
                if (o.status == "confirmed") Text("للمطور: ${o.devAmount.money(c.cfg.currency)} • عمولتك: ${o.commission.money(c.cfg.currency)}", fontSize = 12.sp)
                if (o.status == "pending") Row {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                val comm = (o.price * c.cfg.commission / 100.0).toLong()
                                c.db.collection("orders").document(o.id).update(
                                    mapOf("status" to "confirmed", "commission" to comm, "devAmount" to (o.price - comm), "confirmedAt" to System.currentTimeMillis())
                                ).await(); tick++
                            } catch (e: Exception) { c.toast("${e.message}") }
                        }
                    }) { Text("تأكيد الاستلام") }
                    TextButton(onClick = {
                        scope.launch { try { c.db.collection("orders").document(o.id).update("status", "rejected").await(); tick++ } catch (e: Exception) { } }
                    }) { Text("رفض", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

// ------------------------------------------------------------ Withdrawals
@Composable
private fun WithdrawTab(c: Ctx) {
    val scope = rememberCoroutineScope()
    var ws by remember { mutableStateOf<List<Withdrawal>>(emptyList()) }
    var orders by remember { mutableStateOf<List<Order>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        try {
            ws = c.db.collection("withdrawals").get().await().documents.map { it.toWd() }
                .sortedWith(compareBy<Withdrawal> { if (it.status == "pending") 0 else 1 }.thenByDescending { it.createdAt })
            orders = c.db.collection("orders").whereEqualTo("status", "confirmed").get().await().documents.map { it.toOrder() }
        } catch (e: Exception) { c.toast("${e.message}") }
    }
    fun available(w: Withdrawal): Long {
        val earned = if (w.kind == "dev") orders.filter { it.developerUid == w.userUid }.sumOf { it.devAmount }
        else orders.sumOf { it.commission }
        val others = ws.filter { it.userUid == w.userUid && it.kind == w.kind && it.id != w.id && it.status != "rejected" }.sumOf { it.amount }
        return earned - others
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ws.isEmpty()) item { Text("لا توجد طلبات سحب.") }
        items(ws, key = { it.id }) { w ->
            val av = available(w)
            val bad = w.status == "pending" && w.amount > av
            Card2 {
                Row {
                    Text(w.userName, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Pill(if (w.kind == "commission") "عمولة" else "مطوّر", MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Pill(statusAr(w.status), statusColor(w.status))
                }
                Text("المبلغ: ${w.amount.money(c.cfg.currency)}", fontWeight = FontWeight.Bold)
                Text("البطاقة: ${w.cardNumber}", fontSize = 14.sp)
                Text("الاسم: ${w.cardHolder}", fontSize = 14.sp)
                Text("الرصيد المتاح: ${av.money(c.cfg.currency)}", fontSize = 13.sp, color = if (bad) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurface)
                if (w.status == "pending") Row {
                    TextButton(onClick = {
                        scope.launch { try { c.db.collection("withdrawals").document(w.id).update("status", "done").await(); tick++ } catch (e: Exception) { c.toast("${e.message}") } }
                    }) { Text("تم التحويل") }
                    TextButton(onClick = {
                        scope.launch { try { c.db.collection("withdrawals").document(w.id).update("status", "rejected").await(); tick++ } catch (e: Exception) { } }
                    }) { Text("رفض", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

// ------------------------------------------------------------ Admins
@Composable
private fun AdminsTab(c: Ctx) {
    val scope = rememberCoroutineScope()
    var docs by remember { mutableStateOf<List<DocumentSnapshot>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) { docs = try { c.db.collection("admins").get().await().documents } catch (e: Exception) { emptyList() } }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                "أي حساب يعرف الرمز ويدخله من الترس يصير أدمن. تقدر تشيل أي أدمن من هنا (للمالك فقط).",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(docs, key = { it.id }) { d ->
            Card2 {
                Text(d.getString("email") ?: d.id, fontWeight = FontWeight.Bold)
                if (c.isOwner) TextButton(onClick = {
                    scope.launch { try { c.db.collection("admins").document(d.id).delete().await(); tick++ } catch (e: Exception) { c.toast("${e.message}") } }
                }) { Text("إزالة", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

// ------------------------------------------------------------ Config
@Composable
private fun CfgTab(c: Ctx) {
    val scope = rememberCoroutineScope()
    var pct by remember { mutableStateOf(c.cfg.commission.toString()) }
    var cur by remember { mutableStateOf(c.cfg.currency) }
    var sup by remember { mutableStateOf(c.cfg.supportUrl) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!c.isOwner) Text("التعديل للمالك فقط.", color = MaterialTheme.colorScheme.error)
        Field("نسبة عمولتك %", pct, { pct = it.filter { ch -> ch.isDigit() || ch == '.' } }, number = true)
        Field("العملة", cur, { cur = it })
        Field("رابط الدعم (تلغرام أو واتساب، اختياري)", sup, { sup = it })
        Button(enabled = c.isOwner, onClick = {
            val p = pct.toDoubleOrNull()
            if (p == null || p < 0 || p > 100) { c.toast("النسبة بين 0 و 100"); return@Button }
            scope.launch {
                try {
                    c.db.collection("config").document("public").set(
                        mapOf("commissionPercent" to p, "currency" to cur.trim().ifBlank { "IQD" }, "supportUrl" to sup.trim(), "ownerEmail" to (c.user?.email ?: "").lowercase()),
                        SetOptions.merge()
                    ).await()
                    c.loadPublic(); c.toast("تم الحفظ")
                } catch (e: Exception) { c.toast("${e.message}") }
            }
        }) { Text("حفظ") }
        Text("الرمز يتغير من Firebase: config ← owner ← code.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
