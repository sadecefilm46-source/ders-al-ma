package com.example.kronometre

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

fun fm(m: Long) = (if (m >= 60) "${m / 60} sa " else "") + "${m % 60} dk"
fun mmss(ms: Long): String { val s = (ms + 999) / 1000; return "%02d:%02d".format(s / 60, s % 60) }
fun hms(ms: Long): String { val s = ms / 1000; val h = s / 3600; return (if (h > 0) "$h:" else "") + "%02d:%02d".format(s / 60 % 60, s % 60) }

/** Tüm durum + zamanlayıcı mantığı. UI, TimerService ve bildirim butonu aynı nesneyi kullanır (hepsi ana thread). */
object Store {
    private const val HOUR = 3_600_000L
    private lateinit var sp: SharedPreferences
    lateinit var app: Context; private set

    var credits = 0.0; private set
    var style = "stopwatch"; private set
    var pw = 25; private set                       // çalışma dk
    var pb = 5; private set                        // mola dk
    var sw = false; private set                    // kronometre çalışıyor
    var elapsed = 0L; private set
    var pRun = false; private set                  // pomodoro çalışıyor
    var pPhase = "work"; private set               // work | break
    var pRem = 25 * 60_000L; private set
    var checkUntil = 0L; private set               // saatlik soru bitiş zamanı
    var skipOnb = false; private set
    private var act = 0L                           // kredi kazanılan kesintisiz süre (saatlik soru için)
    private var resumeSw = false
    private var resumeP = false
    private var lastTs = 0L
    private var lastSave = 0L
    val locked = mutableSetOf<String>()
    private val bal = HashMap<String, Long>()          // uygulama -> kalan kullanım hakkı (ms), sadece kullanıldıkça düşer
    val days = HashMap<String, Long>()             // "yyyy-MM-dd" -> çalışılan ms
    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun key(ms: Long): String = fmt.format(java.util.Date(ms))

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        app = ctx.applicationContext
        sp = app.getSharedPreferences("krono", Context.MODE_PRIVATE)
        credits = sp.getString("credits", "0")?.toDoubleOrNull() ?: 0.0
        style = sp.getString("style", "stopwatch") ?: "stopwatch"
        pw = sp.getInt("pw", 25); pb = sp.getInt("pb", 5)
        sw = sp.getBoolean("sw", false); elapsed = sp.getLong("elapsed", 0L)
        pRun = sp.getBoolean("pRun", false); pPhase = sp.getString("pPhase", "work") ?: "work"
        pRem = sp.getLong("pRem", pw * 60_000L)
        act = sp.getLong("act", 0L); checkUntil = sp.getLong("checkUntil", 0L)
        resumeSw = sp.getBoolean("resumeSw", false); resumeP = sp.getBoolean("resumeP", false)
        lastTs = sp.getLong("lastTs", 0L); skipOnb = sp.getBoolean("skipOnb", false)
        locked.addAll(sp.getStringSet("locked", emptySet()) ?: emptySet())
        try { val j = JSONObject(sp.getString("bal", "{}") ?: "{}"); j.keys().forEach { bal[it] = j.getLong(it) } } catch (_: Exception) {}
        try { val j = JSONObject(sp.getString("days", "{}") ?: "{}"); j.keys().forEach { days[it] = j.getLong(it) } } catch (_: Exception) {}
        Notif.channels(app)
    }

    private fun save() {
        lastSave = System.currentTimeMillis()
        sp.edit().putString("credits", credits.toString()).putString("style", style)
            .putInt("pw", pw).putInt("pb", pb).putBoolean("sw", sw).putLong("elapsed", elapsed)
            .putBoolean("pRun", pRun).putString("pPhase", pPhase).putLong("pRem", pRem)
            .putLong("act", act).putLong("checkUntil", checkUntil)
            .putBoolean("resumeSw", resumeSw).putBoolean("resumeP", resumeP)
            .putLong("lastTs", lastTs).putBoolean("skipOnb", skipOnb)
            .putStringSet("locked", locked.toSet())
            .putString("bal", JSONObject(bal as Map<*, *>).toString())
            .putString("days", JSONObject(days as Map<*, *>).toString()).apply()
    }

    // ---- zamanlayıcı ----
    fun tick(now: Long) {
        val dt = (now - lastTs).coerceAtLeast(0); lastTs = now
        advance(dt, now)
        if (checkUntil != 0L && now >= checkUntil) { checkUntil = 0; Notif.cancelCheck(app); save() }
        if (now - lastSave > 2000) save()
    }

    private fun advance(dt0: Long, now: Long) {
        var dt = dt0; var n = 0
        while (dt > 0 && (sw || pRun) && n++ < 200) {
            val counting = sw || (pRun && pPhase == "work")   // molada kredi yok
            var step = dt
            if (counting) step = minOf(step, HOUR - act)
            if (pRun) step = minOf(step, pRem)
            if (sw) elapsed += step
            if (pRun) pRem -= step
            if (counting) {
                credits += step / 1000.0 * 5.0 / 3600.0      // 1 saat = 5 kredi
                days[key(now)] = (days[key(now)] ?: 0L) + step
                act += step
            }
            dt -= step
            if (pRun && pRem <= 0) {
                if (pPhase == "work") { pPhase = "break"; pRem = pb * 60_000L } else { pPhase = "work"; pRem = pw * 60_000L }
                Bell.play()
            }
            if (act >= HOUR) { act = 0; startCheck(now); break }
        }
    }

    private fun startCheck(now: Long) {
        resumeSw = sw; resumeP = pRun; sw = false; pRun = false
        checkUntil = now + 60_000
        Notif.showCheck(app); save()
    }

    /** "Dersin başında mısın?" -> Evet */
    fun confirm(now: Long) {
        if (checkUntil == 0L || now >= checkUntil) return
        sw = resumeSw; pRun = resumeP; checkUntil = 0; lastTs = now
        Notif.cancelCheck(app); save()
        if (sw || pRun) TimerService.start(app)
    }

    private fun clearCheck() { if (checkUntil != 0L) { checkUntil = 0; Notif.cancelCheck(app) } }

    fun toggleSw(now: Long) {
        tick(now); clearCheck()
        if (sw) sw = false else { sw = true; pRun = false; lastTs = now }
        save(); if (sw) TimerService.start(app)
    }
    fun resetSw(now: Long) { tick(now); sw = false; elapsed = 0; save() }

    fun toggleP(now: Long) {
        tick(now); clearCheck()
        if (pRun) pRun = false else {
            if (pPhase == "work" && pRem == pw * 60_000L) Bell.play()   // ders başlıyor
            pRun = true; sw = false; lastTs = now
        }
        save(); if (pRun) TimerService.start(app)
    }
    fun resetP(now: Long) { tick(now); pRun = false; pPhase = "work"; pRem = pw * 60_000L; save() }

    fun adjust(work: Boolean, d: Int): Boolean {
        if (pRun) return false
        if (work) { val o = pw; pw = (o + d).coerceIn(1, 120); if (pPhase == "work" && pRem == o * 60_000L) pRem = pw * 60_000L }
        else { val o = pb; pb = (o + d).coerceIn(1, 60); if (pPhase == "break" && pRem == o * 60_000L) pRem = pb * 60_000L }
        save(); return true
    }

    fun setStyle(s: String) { style = s; save() }
    fun setSkip() { skipOnb = true; save() }

    // ---- kilit / mağaza ----
    fun setLocked(pkg: String, v: Boolean) { if (v) locked.add(pkg) else locked.remove(pkg); save() }
    fun isAllowed(pkg: String, now: Long = 0L) = pkg !in locked || (bal[pkg] ?: 0L) > 0L
    fun remaining(pkg: String, now: Long = 0L) = bal[pkg] ?: 0L

    /** Kilitli uygulama kullanılırken çağrılır: kullanılan süre kadar hakkı düşürür. */
    fun consume(pkg: String, ms: Long) {
        val b = bal[pkg] ?: return
        bal[pkg] = (b - ms).coerceAtLeast(0L)
        if (System.currentTimeMillis() - lastSave > 2000) save()
    }

    /** 1 kredi = 1 dakika. */
    fun buy(pkg: String, minutes: Int, now: Long): Boolean {
        tick(now)
        if (credits < minutes) return false
        credits -= minutes
        bal[pkg] = (bal[pkg] ?: 0L) + minutes * 60_000L      // süre hemen akmaz, uygulama kullanıldıkça düşer
        save(); return true
    }

    // ---- rapor ----
    fun weekHours(now: Long): List<Float> {
        val c = Calendar.getInstance().apply { firstDayOfWeek = Calendar.MONDAY; timeInMillis = now; set(Calendar.DAY_OF_WEEK, Calendar.MONDAY) }
        return (0 until 7).map { val h = (days[key(c.timeInMillis)] ?: 0L) / 3_600_000f; c.add(Calendar.DAY_OF_MONTH, 1); h }
    }
    fun monthHours(now: Long): List<Float> {
        val y = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
        val s = FloatArray(12)
        days.forEach { (k, v) -> if (k.substring(0, 4).toInt() == y) s[k.substring(5, 7).toInt() - 1] += v / 3_600_000f }
        return s.toList()
    }
}

/** Klasik pomodoro zili: 3 vuruşluk çan sesi (dosyasız, kodla üretilir). */
object Bell {
    fun play() {
        Thread {
            try {
                val sr = 22050; val n = sr * 3; val per = sr * 7 / 10
                val buf = ShortArray(n) { i ->
                    val t = (if (i < 2 * per) i % per else i - 2 * per).toDouble() / sr
                    val v = exp(-5.0 * t) * (0.6 * sin(2 * PI * 880 * t) + 0.3 * sin(2 * PI * 1760 * t) + 0.1 * sin(2 * PI * 2640 * t))
                    (v * 26000).toInt().toShort()
                }
                val at = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                at.write(buf, 0, n); at.play(); Thread.sleep(3200); at.release()
            } catch (_: Exception) {}
        }.start()
    }
}

object Notif {
    private const val TIMER = "timer"
    private const val CHECK = "check"
    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)
    private const val IMM = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun channels(c: Context) {
        nm(c).createNotificationChannel(NotificationChannel(TIMER, "Zamanlayıcı", NotificationManager.IMPORTANCE_LOW))
        nm(c).createNotificationChannel(NotificationChannel(CHECK, "Ders sorusu", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun open(c: Context) = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), IMM)

    fun timer(c: Context): Notification {
        val text = when {
            Store.pRun -> "Pomodoro · ${if (Store.pPhase == "work") "Çalışma" else "Mola"} · ${mmss(Store.pRem)}"
            Store.sw -> "Kronometre · ${hms(Store.elapsed)}"
            else -> "Dersin başında mısın? Cevap bekleniyor"
        }
        return Notification.Builder(c, TIMER).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Ders Çalışma").setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(open(c)).build()
    }

    fun showCheck(c: Context) {
        val yes = PendingIntent.getBroadcast(c, 1, Intent(c, ActionReceiver::class.java).setAction("YES"), IMM)
        val action = Notification.Action.Builder(Icon.createWithResource(c, android.R.drawable.ic_menu_send), "Evet", yes).build()
        val n = Notification.Builder(c, CHECK).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Dersin başında mısın?").setContentText("60 saniye içinde cevap vermezsen süre durur.")
            .setAutoCancel(true).setTimeoutAfter(60_000).setContentIntent(open(c)).addAction(action).build()
        nm(c).notify(2, n)
    }

    fun cancelCheck(c: Context) = nm(c).cancel(2)
}

data class AppInfo(val pkg: String, val label: String, val icon: ImageBitmap, val minutes: Long)

object Apps {
    private val icons = HashMap<String, ImageBitmap>()
    private val labels = HashMap<String, String>()
    // Acil arama / ayarlar kilitlenmesin diye listeden çıkarılır
    private val skip = listOf("dialer", "emergency", "incallui", "com.android.settings", "com.android.systemui")

    @Suppress("DEPRECATION")
    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isServiceEnabled(ctx: Context): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val cn = ComponentName(ctx, LockService::class.java)
        return s.split(':').any { it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true) }
    }

    private fun usageToday(ctx: Context): Map<String, Long> {
        if (!hasUsageAccess(ctx)) return emptyMap()
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return usm.queryAndAggregateUsageStats(cal.timeInMillis, System.currentTimeMillis())
            .mapValues { it.value.totalTimeInForeground / 60_000 }
    }

    /** Yüklü, açılabilir uygulamalar + bugünkü kullanım süresi (dk). Arka planda çağır. */
    fun load(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val usage = usageToday(ctx)
        return pm.queryIntentActivities(main, 0)
            .filter { ri -> ri.activityInfo.packageName.let { p -> p != ctx.packageName && skip.none { p.contains(it) } } }
            .distinctBy { it.activityInfo.packageName }
            .map { ri ->
                val p = ri.activityInfo.packageName
                val icon = icons.getOrPut(p) { ri.loadIcon(pm).toBitmap(96, 96).asImageBitmap() }
                AppInfo(p, labels.getOrPut(p) { ri.loadLabel(pm).toString() }, icon, usage[p] ?: 0L)
            }
            .sortedWith(compareByDescending<AppInfo> { it.minutes }.thenBy { it.label.lowercase() })
    }
}
