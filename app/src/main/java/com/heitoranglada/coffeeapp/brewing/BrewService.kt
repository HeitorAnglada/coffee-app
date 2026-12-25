package com.heitoranglada.coffeeapp.brewing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.heitoranglada.coffeeapp.CoffeeApplication
import com.heitoranglada.coffeeapp.MainActivity
import com.heitoranglada.coffeeapp.R
import com.heitoranglada.coffeeapp.domain.BrewMethod
import com.heitoranglada.coffeeapp.domain.Pour
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Mostra o preparo na notificação e mantém o app vivo com a tela apagada ou em outro app. */
class BrewService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val timer: BrewTimer get() = (application as CoffeeApplication).brewing.timer
    private val manager: NotificationManager get() = getSystemService(NotificationManager::class.java)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        // O Android exige a notificação logo depois de iniciar, mesmo que o preparo já tenha acabado.
        val session = timer.session.value
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            build(session),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        when (intent?.action) {
            ACTION_HOLD -> timer.hold()
            ACTION_MARK -> timer.mark { Pour(it, 0.0) }
            ACTION_FINISH -> timer.stop()
        }
        if (!watching) {
            watching = true
            scope.launch {
                timer.session.collectLatest { s ->
                    when {
                        s == null -> finish(keepNotification = false)
                        !s.isRunning -> {
                            manager.notify(NOTIFICATION_ID, build(s))
                            finish(keepNotification = true)
                        }
                        else -> while (isActive) {
                            manager.notify(NOTIFICATION_ID, build(s))
                            delay(1_000 - timer.elapsedMs() % 1_000 + 5)
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(keepNotification: Boolean) {
        ServiceCompat.stopForeground(this, if (keepNotification) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (!keepNotification) manager.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        // Importância baixa: a notificação não apita; quem avisa é a voz, o bipe e a vibração.
        val channel = NotificationChannel(CHANNEL, "Preparo em andamento", NotificationManager.IMPORTANCE_LOW).apply {
            description = "O timer e o próximo despejo enquanto você prepara o café."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun build(s: BrewSession?): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_bb_timer)
            .setColor(0xFFE2653A.toInt())
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (s == null) return builder.setContentTitle("Bloombrew").build()

        val elapsedMs = timer.elapsedMs()
        val t = brewNotificationText(s, (elapsedMs / 1000).toInt())
        builder.setContentTitle(t.title).setContentText(t.text).setSubText(s.title.ifBlank { s.method.label })
        if (s.isRunning) {
            builder.setOngoing(true).setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - elapsedMs)
            if (s.targetSeconds != null) builder.setProgress(s.targetSeconds, (elapsedMs / 1000).toInt().coerceAtMost(s.targetSeconds), false)
            if (t.canHold) builder.addAction(0, "Segurar 10 s", action(ACTION_HOLD, 1))
            if (t.canMark && s.method != BrewMethod.AEROPRESS) builder.addAction(0, "Novo despejo", action(ACTION_MARK, 2))
            builder.addAction(0, if (s.method.isEspresso) "Parar" else "Finalizar", action(ACTION_FINISH, 3))
        } else {
            builder.setAutoCancel(true).setShowWhen(false)
        }
        return builder.build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(name: String, code: Int): PendingIntent = PendingIntent.getService(
        this,
        code,
        Intent(this, BrewService::class.java).setAction(name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val CHANNEL = "brew"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_HOLD = "com.heitoranglada.coffeeapp.HOLD"
        private const val ACTION_MARK = "com.heitoranglada.coffeeapp.MARK"
        private const val ACTION_FINISH = "com.heitoranglada.coffeeapp.FINISH"

        /** Tira a notificação "Pronto em 3:04" depois de salvar ou descartar. */
        fun dismiss(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
    }
}
