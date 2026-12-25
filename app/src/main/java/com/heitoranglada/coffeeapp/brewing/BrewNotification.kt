package com.heitoranglada.coffeeapp.brewing

import com.heitoranglada.coffeeapp.domain.Pour
import com.heitoranglada.coffeeapp.domain.StepKind
import com.heitoranglada.coffeeapp.domain.cumulativeGramsAt
import com.heitoranglada.coffeeapp.domain.formatDuration
import com.heitoranglada.coffeeapp.domain.formatGrams
import com.heitoranglada.coffeeapp.domain.guidedProgress

/** O que a notificação diz em cada momento do preparo. */
data class BrewNotificationText(val title: String, val text: String, val canHold: Boolean = false, val canMark: Boolean = false)

private fun instruction(steps: List<Pour>, index: Int): String = when (steps[index].kind) {
    StepKind.POUR -> "Despeje até ${formatGrams(steps.cumulativeGramsAt(index))}"
    StepKind.STIR -> "Mexa"
    StepKind.FLIP -> "Vire"
    StepKind.PRESS -> "Prense devagar"
    StepKind.DILUTE -> "Dilua até ${formatGrams(steps.cumulativeGramsAt(index))}"
}

fun brewNotificationText(s: BrewSession, elapsedSeconds: Int): BrewNotificationText {
    if (!s.isRunning) return BrewNotificationText("Pronto em ${formatDuration(elapsedSeconds)}", "Toque para dar a nota e salvar.")
    if (s.method.isEspresso) {
        val stop = s.yieldGrams?.let { "Pare em ${formatGrams(it)}" } ?: "Extraindo"
        return BrewNotificationText(stop, if (s.windowMin != null) "Janela de ${s.windowMin} a ${s.windowMax} s" else "Shot livre")
    }
    if (!s.isGuided) {
        val n = s.marks.size
        val isAero = s.marks.any { it.kind != StepKind.POUR }
        val what = if (isAero) "etapa" else "despejo"
        return BrewNotificationText("$n $what${if (n == 1) "" else "s"}", "Preparo livre", canMark = !isAero)
    }
    val progress = guidedProgress(s.steps, elapsedSeconds)
    val next = progress.nextIndex
    val title = if (progress.currentIndex >= 0) instruction(s.steps, progress.currentIndex) else "Prepare-se"
    val text = when {
        next != null -> "Próximo em ${formatDuration(progress.secondsToNext ?: 0)}: ${instruction(s.steps, next).replaceFirstChar { it.lowercase() }}"
        s.targetSeconds != null && elapsedSeconds < s.targetSeconds -> "Última etapa. Alvo: ${formatDuration(s.targetSeconds)}"
        s.targetSeconds != null -> "Tempo-alvo atingido"
        else -> "Última etapa"
    }
    return BrewNotificationText(title, text, canHold = next != null || (s.targetSeconds ?: 0) > elapsedSeconds)
}
