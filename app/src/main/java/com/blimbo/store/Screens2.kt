@file:OptIn(ExperimentalMaterial3Api::class)

package com.blimbo.store

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// ---------------------------------------------------------------- Upload
@Composable
fun UploadScreen(c: Ctx, edit: AppItem?, update: Boolean = false) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(edit?.name ?: "") }
    var desc by remember { mutableStateOf(edit?.description ?: "") }
    var cat by remember { mutableStateOf(edit?.category ?: categories[0]) }
    var version by remember { mutableStateOf(edit?.version ?: "1.0") }
    var price by remember { mutableStateOf((edit?.price ?: 0L).toString()) }
    var icon by remember { mutableStateOf(edit?.iconUrl ?: "") }
    var apkSize by remember { mutableStateOf(edit?.sizeBytes ?: 0L) }
    var hasFile by remember { mutableStateOf(false) }
    var apkLink by remember { mutableStateOf("") }
    var oldLink by remember { mutableStateOf("") }
    var prog by remember { mutableStateOf(-1f) }
    var whatsNew by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errText by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val pickIcon = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val d = imageToDataUri(ctx, uri)
            if (d != null) { icon = d } else { c.toast("تعذر قراءة الصورة") }
        }
    }

    LaunchedEffect(edit?.id) {
        if (edit != null) {
            hasFile = try {
                val fd = c.db.collection("apps").document(edit.id).collection("files").document("main").get().await()
                oldLink = fd.getString("apkUrl") ?: ""
                if (apkLink.isBlank()) apkLink = oldLink
                (fd.getLong("apkParts") ?: 0L) > 0L || oldLink.isNotBlank()
            } catch (e: Exception) { false }
        }
    }

    Page(if (edit == null) "رفع تطبيق" else if (update) "نشر تحديث" else "تعديل التطبيق", { c.pop() }) { pad ->
        if (c.user == null) {
            Box(Modifier.padding(pad).fillMaxSize(), Alignment.Center) {
                Button(onClick = { c.requireLogin() }) { Text("سجّل الدخول أولًا") }
            }
            return@Page
        }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            errText?.let { et ->
                AlertDialog(
                    onDismissRequest = { errText = null },
                    confirmButton = { TextButton(onClick = { errText = null }) { Text("حسنًا") } },
                    title = { Text("تعذر الإرسال") },
                    text = { Text(et, fontSize = 12.sp, modifier = Modifier.verticalScroll(rememberScrollState())) }
                )
            }
            if (edit != null && edit.note.isNotBlank()) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                    Text("ملاحظة المراجع: ${edit.note}", Modifier.padding(12.dp))
                }
            }
            Text(
                if (update) "حط رابط ميديا فاير الجديد، وتقدر تغيّر الاسم والأيقونة. بعد الإرسال يرجع التطبيق للمراجعة، وأثناءها ما يظهر بالمتجر."
                else "حط رابط ميديا فاير للملف وأيقونة التطبيق، وبعد الإرسال يدخل التطبيق قائمة المراجعة.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Field("اسم التطبيق", name, { name = it })
            Field("الوصف", desc, { desc = it }, lines = 4)
            if (update) {
                Field("ما الجديد في هذا التحديث", whatsNew, { whatsNew = it }, lines = 3)
            } else {
                Text("التصنيف")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { k -> FilterChip(selected = cat == k, onClick = { cat = k }, label = { Text(k) }) }
                }
            }
            Field("رقم الإصدار", version, { version = it })
            if (!update) Field("السعر بالدينار (0 = مجاني)", price, { price = it.filter { ch -> ch.isDigit() } }, number = true)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIcon(icon, 72.dp)
                OutlinedButton(onClick = { pickIcon.launch("image/*") }) { Text("اختيار صورة الأيقونة") }
            }
            Field("رابط التحميل (ميديا فاير)", apkLink, { apkLink = it.trim() })
            Text("الصق رابط الملف من ميديا فاير، مثل https://www.mediafire.com/file/...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (prog >= 0f) Text(if (prog > 0.001f) "جاري رفع الملف ${(prog * 100).toInt()}% (لا تطلع من الصفحة ولا تقفل الشاشة)" else "جاري الحفظ...")
            Button(
                enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp),
                onClick = {
                    val p = price.toLongOrNull() ?: 0L
                    if (name.isBlank() || desc.isBlank()) { c.toast("اكتب اسم التطبيق والوصف"); return@Button }
                    if (icon.isBlank()) { c.toast("اختر أيقونة التطبيق من الصور"); return@Button }
                    val link = apkLink.trim()
                    if (link.isBlank()) { c.toast("حط رابط ميديا فاير"); return@Button }
                    if (!link.startsWith("http", ignoreCase = true) || !link.contains("mediafire.com", ignoreCase = true)) { c.toast("الرابط لازم يكون من ميديا فاير"); return@Button }
                    if (update && link == oldLink) { c.toast("حط رابط ميديا فاير الجديد"); return@Button }
                    if (update && edit != null && version.trim() == edit.version.trim()) { c.toast("غيّر رقم الإصدار للتحديث"); return@Button }
                    scope.launch {
                        busy = true
                        try {
                            prog = 0f
                            val now = System.currentTimeMillis()
                            val ref = if (edit != null) c.db.collection("apps").document(edit.id) else c.db.collection("apps").document()
                            val appData = mapOf<String, Any?>(
                                    "name" to name.trim(), "description" to desc.trim(), "category" to cat,
                                    "version" to version.trim(), "price" to p, "iconUrl" to icon,
                                    "developerUid" to c.uid!!, "developerName" to c.userName,
                                    "status" to "pending", "note" to "",
                                    "downloads" to (edit?.downloads ?: 0L),
                                    "sizeBytes" to apkSize, "updatedAt" to now,
                                    "whatsNew" to (if (update) whatsNew.trim() else (edit?.whatsNew ?: "")),
                                    "createdAt" to (edit?.createdAt ?: now)
                            )
                            try {
                                restSetDoc("apps", ref.id, appData)
                            } catch (e1: Exception) {
                                try {
                                    kotlinx.coroutines.withTimeout(45000L) { ref.set(appData).await() }
                                } catch (e2: Exception) {
                                    throw Exception("الطريقة 1: ${e1.message}\nالطريقة 2: ${e2.message}")
                                }
                            }
                            restSaveFilesMain(ref.id, 0, link)
                            c.toast("تم الإرسال للمراجعة")
                            c.pop()
                        } catch (e: Exception) { errText = e.message ?: e.toString() }
                        prog = -1f
                        busy = false
                    }
                }
            ) { Text(if (edit == null) "إرسال للمراجعة" else "حفظ وإعادة الإرسال") }
        }
    }
}

// ---------------------------------------------------------------- My apps
@Composable
fun MyAppsScreen(c: Ctx) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<AppItem>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick, c.user?.uid) {
        val uid = c.uid ?: return@LaunchedEffect
        list = try {
            c.db.collection("apps").whereEqualTo("developerUid", uid).get().await().documents.map { it.toApp() }.sortedByDescending { it.createdAt }
        } catch (e: Exception) { emptyList() }
    }
    Page("تطبيقاتي", { c.pop() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) item { Text("ما رفعت أي تطبيق بعد.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(list, key = { it.id }) { a ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(12.dp).fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(a.iconUrl, 48.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.name, fontWeight = FontWeight.Bold)
                                Text(if (a.price == 0L) "مجاني" else a.price.money(c.cfg.currency), fontSize = 12.sp)
                            }
                            Pill(statusAr(a.status), statusColor(a.status))
                        }
                        if (a.note.isNotBlank()) Text("ملاحظة: ${a.note}", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        Row {
                            TextButton(onClick = { c.push(Screen.Upload(a, true)) }) { Text("نشر تحديث") }
                            TextButton(onClick = { c.push(Screen.Upload(a)) }) { Text("تعديل") }
                            TextButton(onClick = {
                                scope.launch {
                                    try {
                                        val fd = try { c.db.collection("apps").document(a.id).collection("files").document("main").get().await() } catch (e: Exception) { null }
                                        val np = fd?.getLong("apkParts") ?: 0L
                                        if (np > 0L) deleteParts(c.db.collection("apps").document(a.id).collection("apkParts"), np.toInt())
                                        c.db.collection("apps").document(a.id).collection("files").document("main").delete().await()
                                        c.db.collection("apps").document(a.id).delete().await()
                                        tick++
                                    } catch (e: Exception) { c.toast("تعذر الحذف: ${e.message}") }
                                }
                            }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Wallet
suspend fun walletLoad(c: Ctx, kind: String): Pair<Long, List<Withdrawal>> {
    val uid = c.uid!!
    val orders = if (kind == "dev")
        c.db.collection("orders").whereEqualTo("developerUid", uid).whereEqualTo("status", "confirmed").get().await()
    else
        c.db.collection("orders").whereEqualTo("status", "confirmed").get().await()
    val earned = orders.documents.sumOf { (if (kind == "dev") it.getLong("devAmount") else it.getLong("commission")) ?: 0L }
    val ws = c.db.collection("withdrawals").whereEqualTo("userUid", uid).get().await()
        .documents.map { it.toWd() }.filter { it.kind == kind }.sortedByDescending { it.createdAt }
    return earned to ws
}

@Composable
fun WalletScreen(c: Ctx) {
    Page("محفظتي", { c.pop() }) { pad ->
        if (c.user == null) {
            Box(Modifier.padding(pad).fillMaxSize(), Alignment.Center) { Button(onClick = { c.requireLogin() }) { Text("سجّل الدخول أولًا") } }
            return@Page
        }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            WalletCard(c, "dev", "رصيد أرباحي من التطبيقات")
            if (c.isOwner) WalletCard(c, "commission", "محفظة العمولة (تظهر لك فقط)")
            Text(
                "الرصيد هنا سجل حسابات. التحويل الفعلي للبطاقة يتم يدويًا من المالك بعد طلب السحب. " +
                    "اكتب رقم البطاقة فقط، ولا تكتب CVV ولا تاريخ الانتهاء أبدًا.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun WalletCard(c: Ctx, kind: String, title: String) {
    val scope = rememberCoroutineScope()
    var earned by remember { mutableLongStateOf(0L) }
    var ws by remember { mutableStateOf<List<Withdrawal>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var dlg by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    LaunchedEffect(tick) {
        try { val r = walletLoad(c, kind); earned = r.first; ws = r.second; err = "" } catch (e: Exception) { err = e.message ?: "خطأ" }
    }
    val used = ws.filter { it.status != "rejected" }.sumOf { it.amount }
    val available = earned - used
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(available.money(c.cfg.currency), fontSize = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            Text("إجمالي الأرباح: ${earned.money(c.cfg.currency)}", fontSize = 12.sp)
            if (err.isNotBlank()) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            Button(onClick = { dlg = true }, enabled = available > 0) { Text("سحب") }
            ws.take(8).forEach { w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${w.amount.money(c.cfg.currency)} • ${maskCard(w.cardNumber)}", Modifier.weight(1f), fontSize = 13.sp)
                    Pill(statusAr(w.status), statusColor(w.status))
                }
            }
        }
    }
    if (dlg) {
        var amount by remember { mutableStateOf("") }
        var card by remember { mutableStateOf("") }
        var holder by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { dlg = false },
            title = { Text("طلب سحب") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("المبلغ", amount, { amount = it.filter { ch -> ch.isDigit() } }, number = true)
                    Field("رقم البطاقة فقط", card, { card = it.filter { ch -> ch.isDigit() }.take(19) }, number = true)
                    Field("اسم صاحب البطاقة", holder, { holder = it })
                    Text("لا تكتب CVV أو تاريخ الانتهاء.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val a = amount.toLongOrNull() ?: 0L
                    if (a <= 0 || a > available) { c.toast("المبلغ غير صحيح أو أكبر من الرصيد"); return@Button }
                    if (card.length < 12 || holder.isBlank()) { c.toast("اكتب رقم البطاقة والاسم"); return@Button }
                    scope.launch {
                        try {
                            c.db.collection("withdrawals").add(
                                mapOf(
                                    "userUid" to c.uid!!, "userName" to c.userName, "kind" to kind, "amount" to a,
                                    "cardNumber" to card, "cardHolder" to holder.trim(), "status" to "pending",
                                    "createdAt" to System.currentTimeMillis()
                                )
                            ).await()
                            dlg = false; tick++
                            c.toast("تم إرسال طلب السحب")
                        } catch (e: Exception) { c.toast("تعذر الإرسال: ${e.message}") }
                    }
                }) { Text("إرسال") }
            },
            dismissButton = { TextButton(onClick = { dlg = false }) { Text("إلغاء") } }
        )
    }
}

// ---------------------------------------------------------------- Invoices
@Composable
fun InvoicesScreen(c: Ctx) {
    var list by remember { mutableStateOf<List<Order>>(emptyList()) }
    LaunchedEffect(c.user?.uid) {
        val uid = c.uid ?: return@LaunchedEffect
        list = try {
            c.db.collection("orders").whereEqualTo("userUid", uid).get().await().documents.map { it.toOrder() }.sortedByDescending { it.createdAt }
        } catch (e: Exception) { emptyList() }
    }
    Page("فواتيري", { c.pop() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) item { Text("لا توجد فواتير.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(list, key = { it.id }) { o ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row {
                            Text(o.appName, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Pill(statusAr(o.status), statusColor(o.status))
                        }
                        Text("${o.price.money(c.cfg.currency)} • ${o.method}", fontSize = 13.sp)
                        Text("رقم الحوالة: ${o.reference}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Settings
@Composable
fun SettingsScreen(c: Ctx) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var taps by remember { mutableIntStateOf(0) }
    var codeDlg by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { c.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                Text(
                    "الإعدادات", fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        taps++
                        if (taps >= 10) { taps = 0; scope.launch { c.restoreGear() } }
                    }
                )
            }
            val u = c.user
            if (u != null) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(c.userPhoto, 48.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(c.userName, fontWeight = FontWeight.Bold)
                            Text(u.email ?: "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                MenuRow(Icons.Filled.SwapHoriz, "تبديل الحساب") { c.act.signIn(true) }
                MenuRow(Icons.Filled.Receipt, "الفواتير") { c.push(Screen.Invoices) }
                MenuRow(Icons.Filled.AccountBalanceWallet, "محفظتي وسحب الأرباح") { c.push(Screen.Wallet) }
            } else {
                MenuRow(Icons.Filled.Person, "تسجيل الدخول بجوجل") { c.act.signIn(false) }
            }
            MenuRow(Icons.Filled.Palette, "المظهر") { c.push(Screen.Appearance) }
            Spacer(Modifier.height(80.dp))
            if (c.gearVisible) {
                IconButton(
                    onClick = {
                        scope.launch {
                            val has = try { c.db.collection("admins").document(c.uid!!).get().await().exists() } catch (e: Exception) { false }
                            if (has) c.push(Screen.Owner) else codeDlg = true
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally).size(28.dp).alpha(0.35f)
                ) { Icon(Icons.Filled.Settings, null, Modifier.size(18.dp)) }
            }
            Spacer(Modifier.height(90.dp))
        }
        if (c.cfg.supportUrl.isNotBlank()) {
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                FloatingActionButton(onClick = { openUrl(ctx, c.cfg.supportUrl) }, shape = CircleShape, containerColor = MaterialTheme.colorScheme.primary) {
                    Icon(Icons.Filled.SupportAgent, null, tint = MaterialTheme.colorScheme.onPrimary)
                }
                Text("الدعم", fontSize = 12.sp)
            }
        }
    }

    if (codeDlg) {
        var code by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { codeDlg = false },
            title = { Text("الرمز") },
            text = {
                OutlinedTextField(
                    value = code, onValueChange = { code = it }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), label = { Text("اكتب الرمز") }
                )
            },
            confirmButton = {
                Button(enabled = !busy && code.isNotBlank(), onClick = {
                    scope.launch {
                        busy = true
                        val ok = c.tryAdmin(code.trim())
                        busy = false
                        if (ok) { codeDlg = false; c.push(Screen.Owner) }
                        else {
                            codeDlg = false
                            val left = 10 - (c.failed - 10 * c.restores)
                            c.toast(if (left > 0) "رمز غير صحيح (المتبقي $left)" else "انتهت المحاولات")
                        }
                    }
                }) { Text("دخول") }
            },
            dismissButton = { TextButton(onClick = { codeDlg = false }) { Text("إلغاء") } }
        )
    }
}

// ---------------------------------------------------------------- Appearance
@Composable
fun AppearanceScreen(c: Ctx) {
    val t = c.theme
    Page("المظهر", { c.pop() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("الوضع")
            modeNames.forEachIndexed { i, n ->
                Surface(
                    onClick = { c.applyTheme(t.copy(mode = i)) }, shape = RoundedCornerShape(12.dp),
                    color = if (t.mode == i) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(n, Modifier.padding(14.dp)) }
            }
            SectionTitle("لون التطبيق")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                accentColors.forEachIndexed { i, col ->
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(col)
                            .border(if (t.accent == i) 3.dp else 0.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                            .clickable { c.applyTheme(t.copy(accent = i)) }
                    )
                }
            }
            SectionTitle("نوع الخط")
            fontList.forEachIndexed { i, (n, ff) ->
                Surface(
                    onClick = { c.applyTheme(t.copy(font = i)) }, shape = RoundedCornerShape(12.dp),
                    color = if (t.font == i) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("$n — بلمبو ستور Blimbo", Modifier.padding(14.dp), fontFamily = ff) }
            }
            SectionTitle("معاينة")
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                Column(Modifier.padding(16.dp).fillMaxWidth()) {
                    Text("اسم تطبيق", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("وصف قصير للتطبيق", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {}) { Text("تحميل") }
                }
            }
        }
    }
}
