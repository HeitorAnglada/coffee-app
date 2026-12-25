package com.heitoranglada.coffeeapp.brewing

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.heitoranglada.coffeeapp.domain.Cue
import com.heitoranglada.coffeeapp.domain.dueCues
import com.heitoranglada.coffeeapp.domain.espressoCues
import com.heitoranglada.coffeeapp.domain.recipeCues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Acompanha o preparo em andamento fora da tela: dispara os avisos na hora certa, mantém o serviço
 * da notificação vivo e guarda o preparo, para continuar se o Android fechar o app.
 */
class BrewController(
    private val context: Context,
    private val settings: AlertSettingsStore,
    private val scope: CoroutineScope,
) {
    val timer = BrewTimer(SystemClock::elapsedRealtime)
    val alerter = BrewAlerter(context)
    private val store = BrewSessionStore(context)

    fun start() {
        store.load()?.let(timer::restore)
        scope.launch {
            timer.session.collect { s ->
                store.save(s)
                if (s == null) BrewService.dismiss(context)
            }
        }
        scope.launch {
            // Um bloco por preparo em andamento; termina quando ele para.
            timer.session.map { s -> s?.takeIf { it.isRunning }?.startedAt }
                .distinctUntilChangedBy { it }
                .collectLatest { id -> if (id != null) run() }
        }
    }

    private suspend fun run() {
        startService()
        // Com a tela apagada o processador dorme e a contagem atrasaria.
        val wake = context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bloombrew:preparo")
        wake?.acquire(MAX_WAKE_MS)
        try {
            alerter.prepare()
            // Começa em -1 para o aviso do primeiro despejo (0 s); ao retomar, não repete os que já passaram.
            var last = (timer.elapsedMs() / 1000).toInt() - 1
            while (true) {
                val now = (timer.elapsedMs() / 1000).toInt()
                val s = timer.session.value ?: break
                if (now > last) {
                    dueCues(cuesFor(s), last, now).forEach { alerter.play(it, settings.state.value) }
                    last = now
                }
                delay(1_000 - timer.elapsedMs() % 1_000 + 5)
            }
        } finally {
            if (wake?.isHeld == true) wake.release()
            alerter.release()
        }
    }

    private fun cuesFor(s: BrewSession): List<Cue> = when {
        s.windowMin != null && s.windowMax != null -> espressoCues(s.yieldGrams, s.windowMin, s.windowMax)
        s.isGuided -> recipeCues(s.method, s.steps, s.targetSeconds, settings.state.value.leadSeconds)
        else -> emptyList()
    }

    /** O serviço só segura o app vivo e mostra a notificação; se ele não puder subir, o timer segue na tela. */
    private fun startService() {
        runCatching { ContextCompat.startForegroundService(context, Intent(context, BrewService::class.java)) }
    }

    private companion object {
        const val MAX_WAKE_MS = 30 * 60 * 1000L
    }
}
