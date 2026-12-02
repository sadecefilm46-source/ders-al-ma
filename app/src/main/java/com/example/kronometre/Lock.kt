package com.example.kronometre

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Kilitli uygulama öne gelirse: hakkı varsa izin verir ve SADECE o uygulama ekrandayken hakkı düşürür,
 * hakkı yoksa (ya da bittiyse) ana ekrana atıp kilit ekranını gösterir.
 */
class LockService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastKick = 0L
    private var fg: String? = null            // şu an ekranda olan uygulama
    private var last = 0L
    private var imes: Set<String> = emptySet() // klavye paketleri (ön plan sayılmaz)
    private var n = 0

    private val loop = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val dt = (now - last).coerceIn(0L, 5000L); last = now
            if (n++ % 60 == 0) refreshImes()
            val p = fg
            if (p != null && p in Store.locked && screenActive()) {
                Store.consume(p, dt)                       // kullanıldıkça düşer
                if (!Store.isAllowed(p)) kick(p)           // hak bitti
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun refreshImes() {
        try {
            imes = (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .enabledInputMethodList.map { it.packageName }.toSet()
        } catch (_: Exception) {}
    }

    private fun screenActive(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return pm.isInteractive && !km.isKeyguardLocked
    }

    override fun onServiceConnected() {
        Store.init(applicationContext)
        refreshImes(); last = System.currentTimeMillis()
        handler.removeCallbacks(loop); handler.post(loop)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = e.packageName?.toString() ?: return
        if (p == "com.android.systemui" || p in imes) return
        fg = p
        if (p in Store.locked && !Store.isAllowed(p)) kick(p)
    }

    private fun kick(pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastKick < 1500) return
        lastKick = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        startActivity(Intent(this, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("pkg", pkg))
    }

    override fun onInterrupt() {}
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }
}

class LockActivity : ComponentActivity() {
    private var label by mutableStateOf("")

    private fun load(i: Intent?) {
        val p = i?.getStringExtra("pkg") ?: return
        label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() } catch (_: Exception) { p }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        load(intent)
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🔒", fontSize = 56.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("$label kilitli", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text("Ders çalışarak kredi kazan, mağazadan süre al.")
                        Spacer(Modifier.height(24.dp))
                        Button(onClick = {
                            startActivity(Intent(this@LockActivity, MainActivity::class.java).putExtra("tab", "store")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                            finish()
                        }) { Text("Mağazaya git") }
                        TextButton(onClick = { finish() }) { Text("Kapat") }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); load(intent) }
}
