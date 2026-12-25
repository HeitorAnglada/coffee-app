package com.heitoranglada.coffeeapp.brewing

import com.heitoranglada.coffeeapp.domain.BrewMethod
import com.heitoranglada.coffeeapp.domain.HOLD_SECONDS
import com.heitoranglada.coffeeapp.domain.Pour
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Um preparo em andamento. Vive fora da tela, para o timer seguir com o app em segundo plano. */
data class BrewSession(
    /** Identifica este preparo (o relógio de quando começou). */
    val startedAt: Long,
    /** Receita guiada; 0 = preparo livre. */
    val recipeId: Long = 0,
    /** Dose escolhida na receita, se diferente da original. */
    val dose: Double? = null,
    val title: String = "",
    val method: BrewMethod = BrewMethod.V60,
    /** Etapas da receita, já com os "Segurar 10 s". */
    val steps: List<Pour> = emptyList(),
    val targetSeconds: Int? = null,
    val yieldGrams: Double? = null,
    val windowMin: Int? = null,
    val windowMax: Int? = null,
    /** Etapas marcadas no preparo livre. */
    val marks: List<Pour> = emptyList(),
    /** Segundos em que a pessoa segurou a receita (o último pode ser desfeito). */
    val holds: List<Int> = emptyList(),
    /** Tempo final, quando o preparo terminou e falta salvar. */
    val stoppedMs: Long? = null,
) {
    val isGuided: Boolean get() = recipeId != 0L
    val isRunning: Boolean get() = stoppedMs == null

    fun elapsedMs(now: Long): Long = stoppedMs ?: (now - startedAt).coerceAtLeast(0)
}

/** Guarda o preparo em andamento. Só um por vez. */
class BrewTimer(private val clock: () -> Long) {
    private val _session = MutableStateFlow<BrewSession?>(null)
    val session: StateFlow<BrewSession?> = _session.asStateFlow()

    fun elapsedMs(): Long = _session.value?.elapsedMs(clock()) ?: 0L
    private fun elapsedSeconds(): Int = (elapsedMs() / 1000).toInt()

    /** Começa a contar agora. Devolve a sessão, que identifica este preparo. */
    fun start(session: BrewSession): BrewSession = session.copy(startedAt = clock(), stoppedMs = null).also { _session.value = it }

    /** Retoma um preparo guardado quando o Android fechou o app. */
    fun restore(session: BrewSession) {
        _session.compareAndSet(null, session)
    }

    private fun updateRunning(change: (BrewSession) -> BrewSession) = _session.update { s -> if (s == null || !s.isRunning) s else change(s) }

    fun mark(mark: (seconds: Int) -> Pour) = updateRunning { s ->
        val pour = mark(elapsedSeconds())
        val last = s.marks.lastOrNull()
        // Ignora toques duplos no mesmo segundo.
        if (last != null && last.startSeconds == pour.startSeconds && last.kind == pour.kind) s else s.copy(marks = s.marks + pour)
    }

    fun undoMark() = updateRunning { s -> if (s.marks.size <= 1) s else s.copy(marks = s.marks.dropLast(1)) }

    /** Atrasa em 10 s tudo o que ainda não começou, inclusive o tempo-alvo. */
    fun hold() = updateRunning { s ->
        val now = elapsedSeconds()
        s.shifted(now, HOLD_SECONDS).copy(holds = s.holds + now)
    }

    /** Desfaz o último "Segurar" nas etapas que ainda não começaram. */
    fun undoHold() = updateRunning { s ->
        val at = s.holds.lastOrNull() ?: return@updateRunning s
        s.shifted(maxOf(at, elapsedSeconds()), -HOLD_SECONDS).copy(holds = s.holds.dropLast(1))
    }

    private fun BrewSession.shifted(after: Int, by: Int): BrewSession = copy(
        steps = steps.map { if (it.startSeconds > after) it.copy(startSeconds = maxOf(it.startSeconds + by, after + 1)) else it },
        targetSeconds = targetSeconds?.let { if (it > after) maxOf(it + by, after + 1) else it },
    )

    fun stop() = updateRunning { it.copy(stoppedMs = it.elapsedMs(clock())) }

    /** Preparo salvo ou descartado. Só apaga se ainda for aquele. */
    fun clear(startedAt: Long) = _session.update { s -> if (s?.startedAt == startedAt) null else s }
}
