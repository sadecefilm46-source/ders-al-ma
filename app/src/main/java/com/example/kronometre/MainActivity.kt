package com.example.kronometre

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

private val TITLES = listOf("Pomodoro", "Kronometre", "Uygulamalar", "Mağaza", "Rapor", "Takvim")
private val DAYS = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
private val MON = listOf("Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara")
private val MONTHS = listOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")
private val GREEN = Color(0xFF16A34A)
private fun fh(h: Float) = String.format(Locale("tr", "TR"), "%.1f", h)

/** Sadece küçük, hızlı güncellenen parçalar bunu okur; tüm ekran her 50 ms yeniden çizilmez. */
object UiClock { val now = mutableLongStateOf(System.currentTimeMillis()) }

@Composable
fun rememberNow(periodMs: Long): Long {
    var n by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) { while (true) { delay(periodMs); n = System.currentTimeMillis() } }
    return n
}

class MainActivity : ComponentActivity() {
    private val tabRequest = mutableIntStateOf(-1)
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private fun tabOf(i: Intent?) = if (i?.getStringExtra("tab") == "store") 3 else -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(applicationContext)
        tabRequest.intValue = tabOf(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) { val n = System.currentTimeMillis(); Store.tick(n); UiClock.now.longValue = n; delay(50) }
            }
        }
        setContent { AppTheme { Surface(Modifier.fillMaxSize()) { Root(tabRequest.intValue) } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); tabRequest.intValue = tabOf(intent) }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(), content = content)

@Composable
fun Root(tabRequest: Int) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(1) }
    LaunchedEffect(tabRequest) { if (tabRequest >= 0) tab = tabRequest }
    var usageOk by remember { mutableStateOf(Apps.hasUsageAccess(ctx)) }
    var a11yOk by remember { mutableStateOf(Apps.isServiceEnabled(ctx)) }
    var skipped by remember { mutableStateOf(Store.skipOnb) }
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }

    LaunchedEffect(Unit) {
        while (true) { usageOk = Apps.hasUsageAccess(ctx); a11yOk = Apps.isServiceEnabled(ctx); delay(1000) }
    }
    val needApps = tab == 2 || tab == 3
    LaunchedEffect(usageOk, needApps) {
        if (needApps) while (true) { apps = withContext(Dispatchers.Default) { Apps.load(ctx) }; delay(60_000) }
    }

    if (!usageOk && !skipped) { Onboarding { Store.setSkip(); skipped = true }; return }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(TITLES[tab], fontSize = 20.sp, fontWeight = FontWeight.Bold)
                CreditChip()
            }
            Row(Modifier.weight(1f)) {
                Column(Modifier.width(108.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    TITLES.forEachIndexed { i, t -> NavItem(t, tab == i) { tab = i } }
                }
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        0 -> PomoScreen()
                        1 -> TimerScreen()
                        2 -> AppsScreen(apps, usageOk, a11yOk)
                        3 -> StoreScreen(apps)
                        4 -> ReportScreen()
                        else -> CalendarScreen()
                    }
                }
            }
        }
        CheckBanner(Modifier.align(Alignment.TopCenter))
    }
}

@Composable
fun CreditChip() {
    val cs = MaterialTheme.colorScheme
    UiClock.now.longValue
    Text(String.format(Locale("tr", "TR"), "%.2f kredi", Store.credits), color = cs.onPrimary, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(cs.primary, RoundedCornerShape(50)).padding(14.dp, 8.dp).clearAndSetSemantics {})
}

@Composable
fun CheckBanner(modifier: Modifier) {
    val now = UiClock.now.longValue
    if (Store.checkUntil <= now) return
    Card(modifier.systemBarsPadding().padding(12.dp).fillMaxWidth(), elevation = CardDefaults.cardElevation(8.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text("Dersin başında mısın?", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("${(Store.checkUntil - now + 999) / 1000} sn içinde cevap vermezsen süre durur", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { Store.confirm(System.currentTimeMillis()) }) { Text("Evet") }
        }
    }
}

@Composable
fun Onboarding(onSkip: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🔐", fontSize = 56.sp)
        Spacer(Modifier.height(12.dp))
        Text("İzin gerekli", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Telefondaki uygulamaların kullanım sürelerini gösterebilmemiz için kullanım verilerine erişim izni vermen gerekiyor. " +
            "Açılan ekranda Ders Çalışma'yı bulup izni aç, sonra geri dön.", textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Button(onClick = { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("İzin ver") }
        TextButton(onClick = onSkip) { Text("Şimdilik geç") }
    }
}

@Composable
fun NavItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val acc = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(48.dp).background(if (selected) acc else Color.Transparent))
        Text(label, modifier = Modifier.padding(start = 9.dp, end = 4.dp), maxLines = 1, fontSize = 14.sp,
            color = if (selected) acc else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(text, fontSize = 14.sp, color = if (on) cs.onPrimary else cs.onSurfaceVariant,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) cs.primary else Color.Transparent)
            .clickable(onClick = onClick).padding(14.dp, 8.dp))
}

@Composable
fun RoundBtn(text: String, size: Dp = 36.dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) { Text(text, fontSize = 20.sp) }
}

// ---------------- Kronometre ----------------
@Composable
fun TimerScreen() {
    val cs = MaterialTheme.colorScheme
    UiClock.now.longValue
    val ms = Store.elapsed
    val clock = Store.style == "clock"
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.background(cs.surfaceVariant, RoundedCornerShape(50)).padding(3.dp)) {
            Chip("Kronometre", !clock) { Store.setStyle("stopwatch") }
            Chip("Saat", clock) { Store.setStyle("clock") }
        }
        // Kadran, kalan boşluğa sığacak şekilde otomatik boyutlanır
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Dial(ms, clock, Modifier.size(minOf(maxWidth, maxHeight)))
        }
        val s = ms / 1000; val m = s / 60; val h = m / 60
        Text(buildAnnotatedString {
            append((if (h > 0) "$h:" else "") + "%02d:%02d".format(m % 60, s % 60))
            withStyle(SpanStyle(fontSize = 20.sp, color = cs.onSurfaceVariant)) { append(".%02d".format(ms % 1000 / 10)) }
        }, style = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"),
            modifier = Modifier.clearAndSetSemantics {})
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { Store.resetSw(System.currentTimeMillis()) }) { Text("Sıfırla") }
            Button(onClick = { Store.toggleSw(System.currentTimeMillis()) }) { Text(if (Store.sw) "Durdur" else "Başlat") }
        }
        Text("1 saat = 5 kredi · 1 dk = 0,08 kredi", fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

fun DrawScope.hand(c: Offset, deg: Double, len: Float, w: Float, color: Color, tail: Float = 0f) {
    val a = Math.toRadians(deg - 90); val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
    drawLine(color, Offset(c.x - dx * tail, c.y - dy * tail), Offset(c.x + dx * len, c.y + dy * len), strokeWidth = w, cap = StrokeCap.Round)
}

@Composable
fun Dial(ms: Long, clock: Boolean, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Canvas(modifier) {
        val h = size.minDimension / 2
        val c = if (clock) center else Offset(center.x, center.y + h * 0.1f)
        val r = if (clock) h * 0.92f else h * 0.84f
        val sec = (ms / 1000.0) % 60; val min = (ms / 60000.0) % 60; val hr = (ms / 3600000.0) % 12
        if (!clock) {
            drawRoundRect(cs.outline, Offset(c.x - 0.09f * h, center.y - 0.95f * h), Size(0.18f * h, 0.12f * h), CornerRadius(8f))
            drawRect(cs.outline, Offset(c.x - 0.05f * h, c.y - r - 0.02f * h), Size(0.1f * h, 0.06f * h))
        }
        drawCircle(cs.surfaceVariant, r, c)
        for (i in 0 until 60) {
            val big = i % 5 == 0; val a = Math.toRadians(i * 6.0 - 90)
            val r1 = r * 0.88f; val r2 = r * (if (big) 0.74f else 0.81f)
            drawLine(if (big) cs.onSurface else cs.onSurfaceVariant,
                Offset(c.x + cos(a).toFloat() * r1, c.y + sin(a).toFloat() * r1),
                Offset(c.x + cos(a).toFloat() * r2, c.y + sin(a).toFloat() * r2), strokeWidth = if (big) 4f else 2f)
        }
        if (clock) {
            hand(c, hr * 30, r * 0.5f, 12f, cs.onSurface)
            hand(c, min * 6, r * 0.72f, 8f, cs.onSurface)
            hand(c, sec * 6, r * 0.78f, 4f, cs.primary, tail = r * 0.15f)
        } else {
            drawArc(cs.primary, -90f, (sec / 60 * 360).toFloat(), false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r),
                style = Stroke(width = 14f, cap = StrokeCap.Round))
            hand(c, sec * 6, r * 0.66f, 8f, cs.primary, tail = r * 0.12f)
        }
        drawCircle(cs.primary, 14f, c); drawCircle(cs.surfaceVariant, 5f, c)
    }
}

// ---------------- Pomodoro ----------------
@Composable
fun PomoScreen() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    UiClock.now.longValue
    val work = Store.pPhase == "work"
    val total = (if (work) Store.pw else Store.pb) * 60_000L
    val frac = (Store.pRem.toFloat() / total).coerceIn(0f, 1f)
    val color = if (work) cs.primary else GREEN
    fun adj(w: Boolean, d: Int) { if (!Store.adjust(w, d)) Toast.makeText(ctx, "Önce durdur", Toast.LENGTH_SHORT).show() }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(minOf(maxWidth, maxHeight)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2 * 0.88f
                    drawCircle(cs.surfaceVariant, r, center, style = Stroke(14f))
                    drawArc(color, -90f, 360f * frac, false, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r),
                        style = Stroke(width = 14f, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics {}) {
                    Text(mmss(Store.pRem), style = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"))
                    Text(if (work) "Çalışma" else "Mola", color = cs.onSurfaceVariant, fontSize = 14.sp)
                }
            }
        }
        for ((label, v, w) in listOf(Triple("Çalışma", Store.pw, true), Triple("Mola", Store.pb, false))) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).background(cs.surfaceVariant, RoundedCornerShape(14.dp)).padding(10.dp, 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    RoundBtn("−", 32.dp) { adj(w, -1) }
                    Text("$v dk", Modifier.widthIn(min = 44.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    RoundBtn("+", 32.dp) { adj(w, 1) }
                }
            }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { Store.resetP(System.currentTimeMillis()) }) { Text("Sıfırla") }
            Button(onClick = { Store.toggleP(System.currentTimeMillis()) }) { Text(if (Store.pRun) "Durdur" else "Başlat") }
        }
        Text("Kredi sadece çalışma süresinde birikir", fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

// ---------------- Uygulamalar / Mağaza ----------------
@Composable
fun PermCard(text: String, btn: String, onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text(text, fontSize = 14.sp); Spacer(Modifier.height(8.dp)); Button(onClick = onClick) { Text(btn) }
        }
    }
}

@Composable
fun AppsScreen(apps: List<AppInfo>, usageOk: Boolean, a11yOk: Boolean) {
    val ctx = LocalContext.current
    var locked by remember { mutableStateOf(Store.locked.toSet()) }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!usageOk) item { PermCard("Kullanım sürelerini görmek için erişim izni ver.", "İzin ver") {
            ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }
        if (!a11yOk) item { PermCard("Kilitlemek için \"Ders Çalışma\" erişilebilirlik servisini aç.", "Servisi aç") {
            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
        items(apps, key = { it.pkg }) { a ->
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Image(a.icon, null, Modifier.size(40.dp))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(a.label, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("Bugün: ${fm(a.minutes)}" + if (a.pkg in locked) " · kilitli" else "", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Checkbox(checked = a.pkg in locked, onCheckedChange = { Store.setLocked(a.pkg, it); locked = Store.locked.toSet() })
            }
        }
    }
}

@Composable
fun StoreScreen(apps: List<AppInfo>) {
    val ctx = LocalContext.current
    val now = rememberNow(1000)
    val sel = remember { mutableStateMapOf<String, Int>() }
    val list = apps.filter { it.pkg in Store.locked }
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Henüz kilitli uygulama yok.\nUygulamalar sekmesinden bir uygulama seç.", textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.pkg }) { a ->
            val n = sel[a.pkg] ?: 1
            val left = Store.remaining(a.pkg, now)
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(a.icon, null, Modifier.size(40.dp))
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(a.label, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(if (left > 0) "Kalan hak: ${mmss(left)} (kullanıldıkça düşer)" else "Kilitli", fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RoundBtn("▲", 40.dp) { sel[a.pkg] = minOf(999, n + 1) }
                        RoundBtn("▼", 40.dp) { sel[a.pkg] = maxOf(1, n - 1) }
                    }
                    Text("$n dk\n= $n kredi", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                }
                Button(onClick = {
                    val ok = Store.buy(a.pkg, n, System.currentTimeMillis())
                    if (ok) sel[a.pkg] = 1
                    Toast.makeText(ctx, if (ok) "$n dk kullanım hakkı alındı" else "Yetersiz kredi: $n gerekli, " + "%.2f".format(Store.credits) + " var", Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Satın al") }
            }
        }
    }
}

// ---------------- Rapor ----------------
@Composable
fun Chart(values: List<Float>, labels: List<String>, hi: Int, dec: Boolean, small: Boolean) {
    val cs = MaterialTheme.colorScheme
    val mx = maxOf(1f, values.maxOrNull() ?: 0f)
    val fs = if (small) 9.sp else 11.sp
    Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(if (dec) fh(v) else "${Math.round(v)}", fontSize = fs, color = cs.onSurfaceVariant, maxLines = 1)
                Box(Modifier.fillMaxWidth().height((v / mx * 95f).dp.coerceAtLeast(2.dp))
                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                    .background(cs.primary.copy(alpha = if (i == hi) 1f else 0.55f)))
                Text(labels[i], fontSize = fs, color = cs.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
fun ReportScreen() {
    val now = rememberNow(2000)
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val week = Store.weekHours(now)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Text("Bu hafta (saat) · toplam ${fh(week.sum())}", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
        Chart(week, DAYS, (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7, dec = true, small = false)
        Text("${cal.get(Calendar.YEAR)} aylık toplam (saat)", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
        Chart(Store.monthHours(now), MON, cal.get(Calendar.MONTH), dec = false, small = true)
    }
}

// ---------------- Takvim ----------------
@Composable
fun CalendarScreen() {
    val now = rememberNow(2000)
    val cs = MaterialTheme.colorScheme
    var off by remember { mutableIntStateOf(0) }
    var sel by remember { mutableStateOf(Store.key(now)) }
    val cal = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, off) }
    val y = cal.get(Calendar.YEAR); val m = cal.get(Calendar.MONTH)
    val first = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val dim = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val today = Store.key(now)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            RoundBtn("‹", 38.dp) { off-- }
            Text("${MONTHS[m]} $y", fontWeight = FontWeight.Bold)
            RoundBtn("›", 38.dp) { off++ }
        }
        Row(Modifier.fillMaxWidth()) { DAYS.forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, color = cs.onSurfaceVariant) } }
        for (r in 0 until (first + dim + 6) / 7) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val d = r * 7 + c - first + 1
                    if (d < 1 || d > dim) { Spacer(Modifier.weight(1f).aspectRatio(1f)); continue }
                    val k = "%04d-%02d-%02d".format(y, m + 1, d)
                    val hrs = (Store.days[k] ?: 0L) / 3_600_000f
                    val bd = when (k) { sel -> cs.primary; today -> GREEN; else -> Color.Transparent }
                    Column(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(RoundedCornerShape(8.dp))
                        .background(lerp(cs.surfaceVariant, cs.primary, minOf(0.55f, hrs / 5f * 0.55f)))
                        .border(2.dp, bd, RoundedCornerShape(8.dp)).clickable { sel = k },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("$d", fontSize = 12.sp)
                        if (hrs > 0) Text(fh(hrs), fontSize = 9.sp, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
        val p = sel.split('-')
        val date = Calendar.getInstance().apply { set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt()) }.time
        Column(Modifier.fillMaxWidth().padding(top = 14.dp).background(cs.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp)) {
            Text(SimpleDateFormat("d MMMM yyyy EEEE", Locale("tr", "TR")).format(date), fontWeight = FontWeight.SemiBold)
            Text("${fm((Store.days[sel] ?: 0L) / 60_000)} çalıştın", color = cs.onSurfaceVariant)
        }
        Text("Kutudaki sayı o gün çalışılan saattir. Koyu kutu daha çok çalışma demektir.", fontSize = 12.sp,
            color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    }
}
