package com.example.kronometre

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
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

/** Kilitli bir uygulama öne gelirse ana ekrana atar ve kilit ekranını gösterir. */
class LockService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastKick = 0L

    private var lastPoll = System.currentTimeMillis()

    // Her saniye ucuz bir zaman kontrolü. Pencere sorgusu (ağır) sadece bir uygulamanın
    // geçici süresi bittiği anda, bir kez yapılır.
    private val poll = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (Store.expiredBetween(lastPoll, now)) rootInActiveWindow?.packageName?.toString()?.let { enforce(it) }
            lastPoll = now
            handler.postDelayed(this, 1000)
        }
    }

    override fun onServiceConnected() {
        Store.init(applicationContext)
        handler.removeCallbacks(poll); handler.post(poll)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) e.packageName?.toString()?.let { enforce(it) }
    }

    private fun enforce(pkg: String) {
        if (pkg == packageName) return
        val now = System.currentTimeMillis()
        if (Store.isAllowed(pkg, now) || now - lastKick < 1500) return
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
