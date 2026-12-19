@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.blimbo.store

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Main : Screen
    data class Detail(val app: AppItem) : Screen
    data object Settings : Screen
    data object Appearance : Screen
    data class Upload(val edit: AppItem?, val update: Boolean = false) : Screen
    data object MyApps : Screen
    data object Wallet : Screen
    data object Invoices : Screen
    data object Owner : Screen
}

class Ctx(val act: MainActivity) {
    val auth: FirebaseAuth = FirebaseAuth.getInstance()
    val db: FirebaseFirestore = FirebaseFirestore.getInstance(com.google.firebase.FirebaseApp.getInstance(), "default")
    var user by mutableStateOf<FirebaseUser?>(auth.currentUser)
    var cfg by mutableStateOf(PubCfg())
    var isOwner by mutableStateOf(false)
    var failed by mutableLongStateOf(0L)
    var restores by mutableLongStateOf(0L)
    var loginPrompt by mutableStateOf(false)
    val stack = mutableStateListOf<Screen>(Screen.Main)
    private val prefs = act.getSharedPreferences("blimbo", 0)
    var theme by mutableStateOf(ThemePrefs(prefs.getInt("mode", 0), prefs.getInt("accent", 0), prefs.getInt("font", 0)))

    val uid: String? get() = user?.uid
    var customName by mutableStateOf("")
    var customPhoto by mutableStateOf("")
    val userName: String get() = if (customName.isNotBlank()) customName else (user?.displayName ?: user?.email ?: "")
    val userPhoto: String get() = if (customPhoto.isNotBlank()) customPhoto else (user?.photoUrl?.toString() ?: "")
    val gearVisible: Boolean get() = user != null && failed - 10 * restores < 10

    fun applyTheme(t: ThemePrefs) {
        theme = t
        prefs.edit().putInt("mode", t.mode).putInt("accent", t.accent).putInt("font", t.font).apply()
    }

    fun toast(s: String) = Toast.makeText(act, s, Toast.LENGTH_LONG).show()
    fun push(s: Screen) { stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun requireLogin(): Boolean {
        if (user == null) { loginPrompt = true; return false }
        return true
    }

    suspend fun loadPublic() {
        try {
            val d = db.collection("config").document("public").get().await()
            if (d.exists()) cfg = PubCfg(d.getDouble("commissionPercent") ?: 10.0, d.getString("currency") ?: "IQD", d.getString("supportUrl") ?: "")
        } catch (e: Exception) { }
    }

    suspend fun refreshUser() {
        val u = auth.currentUser
        if (u == null) { isOwner = false; failed = 0; restores = 0; customName = ""; customPhoto = ""; return }
        try {
            val ref = db.collection("users").document(u.uid)
            ref.set(
                mapOf("name" to (u.displayName ?: ""), "email" to (u.email ?: "").lowercase(), "photo" to (u.photoUrl?.toString() ?: "")),
                SetOptions.merge()
            ).await()
            val d = ref.get().await()
            failed = d.getLong("failedAttempts") ?: 0L
            restores = d.getLong("restores") ?: 0L
            customName = d.getString("customName") ?: ""
            customPhoto = d.getString("customPhoto") ?: ""
        } catch (e: Exception) { }
        isOwner = try { db.collection("config").document("ownerCheck").get().await(); true } catch (e: Exception) { false }
        loadPublic()
    }

    suspend fun saveProfile(name: String, photo: String) {
        val u = user ?: return
        customName = name
        customPhoto = photo
        kotlinx.coroutines.withTimeout(20000L) {
            db.collection("users").document(u.uid).set(
                mapOf("customName" to name, "customPhoto" to photo), SetOptions.merge()
            ).await()
        }
    }

    /** true = code accepted (admin document created). */
    suspend fun tryAdmin(code: String): Boolean {
        val u = user ?: return false
        return try {
            db.collection("admins").document(u.uid).set(mapOf("code" to code, "email" to (u.email ?: ""))).await()
            true
        } catch (e: Exception) {
            val denied = e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
            if (denied) {
                try { db.collection("users").document(u.uid).update("failedAttempts", FieldValue.increment(1)).await() } catch (e2: Exception) { }
                refreshUser()
            } else toast("خطأ بالاتصال: ${e.message}")
            false
        }
    }

    suspend fun restoreGear() {
        val u = user ?: return
        if (gearVisible) return
        try { db.collection("users").document(u.uid).update("restores", failed / 10).await() } catch (e: Exception) { }
        refreshUser()
    }
}

class MainActivity : ComponentActivity() {
    lateinit var c: Ctx

    private val gClient by lazy {
        val id = resources.getIdentifier("default_web_client_id", "string", packageName)
        val b = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail()
        if (id != 0) b.requestIdToken(getString(id))
        GoogleSignIn.getClient(this, b.build())
    }

    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        try {
            val acc = GoogleSignIn.getSignedInAccountFromIntent(r.data).getResult(ApiException::class.java)
            val cred = GoogleAuthProvider.getCredential(acc.idToken, null)
            FirebaseAuth.getInstance().signInWithCredential(cred).addOnCompleteListener { t ->
                if (t.isSuccessful) c.loginPrompt = false
                else c.toast("فشل تسجيل الدخول: ${t.exception?.message ?: ""}")
            }
        } catch (e: ApiException) {
            val hint = if (e.statusCode == 10) " (بصمة SHA-1 أو ملف google-services.json غير مطابق)" else ""
            c.toast("تعذر تسجيل الدخول، رمز ${e.statusCode}$hint")
        }
    }

    fun signIn(switchAccount: Boolean) {
        if (resources.getIdentifier("default_web_client_id", "string", packageName) == 0) {
            c.toast("ملف google-services.json ناقص: فعّل Google بـ Authentication ونزّل الملف من جديد")
            return
        }
        if (switchAccount) {
            FirebaseAuth.getInstance().signOut()
            gClient.signOut().addOnCompleteListener { launcher.launch(gClient.signInIntent) }
        } else launcher.launch(gClient.signInIntent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        c = Ctx(this)
        setContent { Root(c) }
    }
}

@Composable
fun Root(c: Ctx) {
    BlimboTheme(c.theme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val scope = rememberCoroutineScope()
            DisposableEffect(Unit) {
                val l = FirebaseAuth.AuthStateListener { a ->
                    c.user = a.currentUser
                    scope.launch { c.refreshUser() }
                }
                c.auth.addAuthStateListener(l)
                onDispose { c.auth.removeAuthStateListener(l) }
            }
            LaunchedEffect(Unit) { c.loadPublic() }
            BackHandler(c.stack.size > 1) { c.pop() }
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                when (val s = c.stack.last()) {
                    is Screen.Main -> MainScreen(c)
                    is Screen.Detail -> DetailScreen(c, s.app)
                    is Screen.Settings -> SettingsScreen(c)
                    is Screen.Appearance -> AppearanceScreen(c)
                    is Screen.Upload -> UploadScreen(c, s.edit, s.update)
                    is Screen.MyApps -> MyAppsScreen(c)
                    is Screen.Wallet -> WalletScreen(c)
                    is Screen.Invoices -> InvoicesScreen(c)
                    is Screen.Owner -> OwnerScreen(c)
                }
            }
            if (c.loginPrompt) {
                AlertDialog(
                    onDismissRequest = { c.loginPrompt = false },
                    title = { Text("سجّل الدخول") },
                    text = { Text("تسجيل الدخول بحساب جوجل مطلوب لتحميل التطبيقات ورفعها.") },
                    confirmButton = { Button(onClick = { c.act.signIn(false) }) { Text("الدخول بجوجل") } },
                    dismissButton = { TextButton(onClick = { c.loginPrompt = false }) { Text("لاحقًا") } }
                )
            }
        }
    }
}

@Composable
fun MainScreen(c: Ctx) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.Home, null) }, label = { Text("الرئيسية") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Filled.Person, null) }, label = { Text("حسابي") })
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            if (tab == 0) HomeTab(c) else AccountTab(c)
        }
    }
}

@Composable
fun HomeTab(c: Ctx) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppItem>>(emptyList()) }
    var ads by remember { mutableStateOf<List<Ad>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("الكل") }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try {
            apps = c.db.collection("apps").whereEqualTo("status", "approved").get().await()
                .documents.map { it.toApp() }.sortedByDescending { it.createdAt }
        } catch (e: Exception) { err = e.message ?: "خطأ" }
        try {
            val now = System.currentTimeMillis()
            ads = c.db.collection("ads").get().await().documents.map { it.toAd() }
                .filter { it.active && (it.expiresAt == 0L || it.expiresAt > now) && it.imageUrl.isNotBlank() }
                .sortedBy { it.order }
        } catch (e: Exception) { }
        loading = false
    }

    val shown = apps.filter {
        (cat == "الكل" || it.category == cat) &&
            (query.isBlank() || it.name.contains(query, true) || it.description.contains(query, true))
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.logo), null, Modifier.size(40.dp).clip(CircleShape))
                Spacer(Modifier.width(10.dp))
                Text("Blimbo Store", fontSize = 22.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { tick++ }) { Icon(Icons.Filled.Refresh, null) }
                IconButton(onClick = { c.push(Screen.Settings) }) { Icon(Icons.Filled.Settings, null) }
            }
        }
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("ابحث عن تطبيق أو لعبة") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("الكل") + categories) { name ->
                    FilterChip(selected = cat == name, onClick = { cat = name }, label = { Text(name) })
                }
            }
        }
        if (ads.isNotEmpty()) item { AdBanner(ads) { openUrl(ctx, it) } }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() } }
        if (err.isNotBlank()) item { Text("تعذر التحميل: $err", color = MaterialTheme.colorScheme.error) }
        if (!loading && err.isBlank() && shown.isEmpty()) {
            item { Text("لا توجد تطبيقات بعد.", Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(shown, key = { it.id }) { a -> AppRow(c, a) }
    }
}

@Composable
fun AdBanner(ads: List<Ad>, onOpen: (String) -> Unit) {
    val pager = rememberPagerState(pageCount = { ads.size })
    var playing by remember { mutableStateOf<Ad?>(null) }
    LaunchedEffect(pager.currentPage, ads.size, playing) {
        if (ads.size > 1 && playing == null) {
            val cur = pager.currentPage.coerceIn(0, ads.lastIndex)
            delay(ads[cur].durationSec.coerceAtLeast(2L) * 1000L)
            pager.animateScrollToPage((cur + 1) % ads.size)
        }
    }
    playing?.let { ad ->
        AdVideoDialog(ad, FirebaseFirestore.getInstance(com.google.firebase.FirebaseApp.getInstance(), "default"), onOpen) { playing = null }
    }
    Column {
        HorizontalPager(state = pager, pageSpacing = 8.dp) { i ->
            val ad = ads[i]
            Box(
                Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp))
                    .clickable {
                        if (ad.videoUrl.isNotBlank() || ad.videoParts > 0L) playing = ad else if (ad.linkUrl.isNotBlank()) onOpen(ad.linkUrl)
                    }
            ) {
                AdImage(ad.imageUrl, Modifier.fillMaxSize())
                if (ad.videoUrl.isNotBlank() || ad.videoParts > 0L) {
                    Icon(
                        Icons.Filled.PlayCircle, contentDescription = null, tint = Color.White,
                        modifier = Modifier.align(Alignment.Center).size(56.dp)
                    )
                }
            }
        }
        if (ads.size > 1) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
                repeat(ads.size) { i ->
                    Box(
                        Modifier.padding(2.dp).size(if (i == pager.currentPage) 8.dp else 6.dp).clip(CircleShape)
                            .background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    )
                }
            }
        }
    }
}

@Composable
fun AppRow(c: Ctx, a: AppItem) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { c.push(Screen.Detail(a)) }.padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(a.iconUrl, 64.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
            Text("${a.category} • ${a.developerName}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(if (a.price == 0L) "مجاني" else a.price.money(c.cfg.currency), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun AccountTab(c: Ctx) {
    val u = c.user
    var showProfile by remember { mutableStateOf(false) }
    if (showProfile) ProfileDialog(c) { showProfile = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (u == null) {
            Spacer(Modifier.height(40.dp))
            Image(painterResource(R.drawable.logo), null, Modifier.size(120.dp).align(Alignment.CenterHorizontally).clip(CircleShape))
            Text("Blimbo Store", fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.CenterHorizontally))
            Text("تصفح المتجر بحرية، وسجّل الدخول عند التحميل أو رفع تطبيق.", textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(16.dp))
            Button(onClick = { c.act.signIn(false) }, Modifier.fillMaxWidth().height(52.dp)) { Text("الدخول بحساب جوجل") }
            MenuRow(Icons.Filled.Settings, "الإعدادات") { c.push(Screen.Settings) }
            MenuRow(Icons.Filled.Palette, "المظهر") { c.push(Screen.Appearance) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(c.userPhoto, 64.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(c.userName, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(u.email ?: "", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
            MenuRow(Icons.Filled.Person, "تعديل الاسم والصورة") { showProfile = true }
            MenuRow(Icons.Filled.CloudUpload, "رفع تطبيق جديد") { c.push(Screen.Upload(null)) }
            MenuRow(Icons.Filled.Apps, "تطبيقاتي") { c.push(Screen.MyApps) }
            MenuRow(Icons.Filled.AccountBalanceWallet, "محفظتي وسحب الأرباح") { c.push(Screen.Wallet) }
            MenuRow(Icons.Filled.Receipt, "فواتيري") { c.push(Screen.Invoices) }
            MenuRow(Icons.Filled.Palette, "المظهر") { c.push(Screen.Appearance) }
            MenuRow(Icons.Filled.Settings, "الإعدادات") { c.push(Screen.Settings) }
            MenuRow(Icons.Filled.SwapHoriz, "تبديل الحساب") { c.act.signIn(true) }
            MenuRow(Icons.AutoMirrored.Filled.Logout, "تسجيل الخروج") {
                c.auth.signOut()
                com.google.android.gms.auth.api.signin.GoogleSignIn.getClient(
                    c.act, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
                ).signOut()
            }
        }
    }
}

@Composable
fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Text(text, fontSize = 16.sp)
        }
    }
}

@Composable
fun DetailScreen(c: Ctx, app: AppItem) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var order by remember { mutableStateOf<Order?>(null) }
    var methods by remember { mutableStateOf<List<PayMethod>>(emptyList()) }
    var chosen by remember { mutableStateOf<PayMethod?>(null) }
    var ref by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var avg by remember { mutableStateOf(0.0) }
    var rn by remember { mutableIntStateOf(0) }
    val paid = app.price > 0
    val confirmed = order?.status == "confirmed"

    LaunchedEffect(c.user?.uid, reload) {
        order = null
        val uid = c.uid ?: return@LaunchedEffect
        if (paid) {
            order = try {
                val d = c.db.collection("orders").document("${uid}_${app.id}").get().await()
                if (d.exists()) d.toOrder() else null
            } catch (e: Exception) { null }
            methods = try {
                c.db.collection("paymentMethods").get().await().documents.map { it.toPay() }.filter { it.enabled }
            } catch (e: Exception) { emptyList() }
        }
    }

    fun download() {
        if (!c.requireLogin()) return
        scope.launch {
            busy = true
            try {
                val token = restToken()
                val fj = withRetry { withContext(Dispatchers.IO) { restGet("apps/${app.id}/files/main", token) } }
                val flds = fj.getJSONObject("fields")
                val nParts = flds.optJSONObject("apkParts")?.optString("integerValue")?.toLongOrNull() ?: 0L
                val url = flds.optJSONObject("apkUrl")?.optString("stringValue") ?: ""
                progress = 0f
                val f: java.io.File
                if (nParts > 0L) {
                    f = java.io.File(java.io.File(ctx.cacheDir, "apks"), "${app.id}.apk")
                    restDownloadParts("apps/${app.id}/apkParts", nParts.toInt(), f, token) { p -> progress = p }
                } else if (url.isNotBlank()) {
                    val got = try {
                        withContext(Dispatchers.IO) { downloadApk(ctx, resolveDirectLink(url), app.id) { p -> progress = p } }
                    } catch (e: Exception) { null }
                    if (got == null) {
                        // direct download failed: send the user to the MediaFire page instead
                        progress = null
                        try { c.db.collection("apps").document(app.id).update("downloads", FieldValue.increment(1)) } catch (e2: Exception) { }
                        openUrl(ctx, url)
                        busy = false
                        return@launch
                    }
                    f = got
                } else {
                    throw Exception("لا يوجد ملف للتحميل")
                }
                progress = null
                val safeName = app.name.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".apk"
                val saved = withContext(Dispatchers.IO) { saveToDownloads(ctx, f, safeName) }
                if (!saved) throw Exception("تعذر حفظ الملف في مجلد التنزيلات")
                c.toast("تم تحميل الملف في مجلد التنزيلات (Download). افتحه من الملفات لتثبيته")
                try { c.db.collection("apps").document(app.id).update("downloads", FieldValue.increment(1)) } catch (e: Exception) { }
                try { f.delete() } catch (e: Exception) { }
            } catch (e: Exception) {
                progress = null
                c.toast("فشل التحميل: ${e.message}")
            }
            busy = false
        }
    }

    fun sendOrder() {
        val m = chosen ?: return c.toast("اختر طريقة الدفع")
        if (ref.isBlank()) return c.toast("اكتب رقم الحوالة")
        scope.launch {
            busy = true
            try {
                val uid = c.uid!!
                c.db.collection("orders").document("${uid}_${app.id}").set(
                    mapOf(
                        "userUid" to uid, "userName" to c.userName, "appId" to app.id, "appName" to app.name,
                        "developerUid" to app.developerUid, "price" to app.price, "method" to m.name,
                        "reference" to ref.trim(), "status" to "pending", "createdAt" to System.currentTimeMillis()
                    )
                ).await()
                c.toast("تم إرسال الطلب، بانتظار تأكيد الاستلام")
                reload++
            } catch (e: Exception) { c.toast("تعذر الإرسال: ${e.message}") }
            busy = false
        }
    }

    Page(app.name, { c.pop() }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.iconUrl, 88.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(app.name, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(app.developerName, color = MaterialTheme.colorScheme.primary)
                    Text(app.category, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    StatBox(if (rn > 0) String.format(java.util.Locale.US, "%.1f ★", avg) else "—", "$rn تقييم")
                    StatBox("${app.downloads}", "تحميل")
                    StatBox(sizeText(app.sizeBytes), "الحجم")
                    StatBox(app.version, "الإصدار")
                }
            }
            Text(
                "تاريخ النشر: ${dateText(app.createdAt)} • آخر تحديث: ${dateText(if (app.updatedAt > 0L) app.updatedAt else app.createdAt)}",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when {
                !paid || confirmed -> {
                    Button(onClick = { download() }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Icon(Icons.Filled.Download, null); Spacer(Modifier.width(8.dp))
                        Text(if (paid) "تحميل (تم الشراء)" else "تحميل")
                    }
                    progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                }
                order?.status == "pending" -> {
                    Pill("طلب الشراء بانتظار تأكيد الاستلام", statusColor("pending"))
                    Text("رقم الحوالة: ${order?.reference}", fontSize = 13.sp)
                }
                else -> {
                    if (order?.status == "rejected") {
                        Pill("تم رفض الطلب السابق", statusColor("rejected"))
                    }
                    Text("السعر: ${app.price.money(c.cfg.currency)}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (c.user == null) {
                        Button(onClick = { c.requireLogin() }, Modifier.fillMaxWidth().height(52.dp)) { Text("سجّل الدخول للشراء") }
                    } else {
                        Text("حوّل المبلغ بإحدى الطرق ثم اكتب رقم الحوالة:", fontSize = 14.sp)
                        if (methods.isEmpty()) Text("لا توجد طرق دفع مفعّلة حاليًا.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        methods.forEach { m ->
                            Surface(
                                onClick = { chosen = m }, shape = RoundedCornerShape(12.dp),
                                color = if (chosen?.id == m.id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(m.name, fontWeight = FontWeight.Bold)
                                    Text(m.instructions, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Field("رقم الحوالة", ref, { ref = it })
                        Button(onClick = { sendOrder() }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("أرسلت المبلغ") }
                        if (order?.status == "rejected") {
                            TextButton(onClick = {
                                scope.launch {
                                    try { c.db.collection("orders").document("${c.uid}_${app.id}").delete().await(); reload++ } catch (e: Exception) { }
                                }
                            }) { Text("مسح الطلب المرفوض") }
                        }
                    }
                }
            }
            if (app.whatsNew.isNotBlank()) {
                SectionTitle("ما الجديد")
                Text(app.whatsNew, lineHeight = 22.sp)
            }
            SectionTitle("الوصف")
            Text(app.description, lineHeight = 22.sp)
            ReviewsSection(c, app) { a, n -> avg = a; rn = n }
        }
    }
}
