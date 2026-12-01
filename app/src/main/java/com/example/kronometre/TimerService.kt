package com.example.kronometre

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat

/** Zamanlayıcı çalışırken (uygulama arka plandayken de) süreyi, kredi ve saatlik soruyu yürütür. */
class TimerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val loop = object : Runnable {
        override fun run() {
            Store.tick(System.currentTimeMillis())
            if (!Store.sw && !Store.pRun && Store.checkUntil == 0L) { stopSelf(); return }
            getSystemService(android.app.NotificationManager::class.java).notify(1, Notif.timer(this@TimerService))
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Store.init(applicationContext)
        val n = Notif.timer(this)
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        handler.removeCallbacks(loop); handler.post(loop)
        return START_NOT_STICKY
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }

    companion object {
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, TimerService::class.java))
    }
}

/** Bildirimdeki "Evet" butonu. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx); Store.confirm(System.currentTimeMillis())
    }
}
