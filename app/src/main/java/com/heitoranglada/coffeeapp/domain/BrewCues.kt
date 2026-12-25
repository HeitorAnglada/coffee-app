package com.heitoranglada.coffeeapp.domain

/** Tempo que "Segurar" acrescenta. */
const val HOLD_SECONDS = 10

enum class CueKind {
    /** Vem aí uma etapa. */
    PREPARE,

    /** 3, 2, 1. */
    COUNT,

    /** É agora. */
    GO,

    /** Chegou no tempo-alvo (ou na janela do espresso). */
    TARGET,
}

/** Um aviso do preparo: quando acontece e o que a voz diz (null = só som e vibração). */
data class Cue(val atSeconds: Int, val kind: CueKind, val speech: String? = null)

/** O que a voz diz antes de cada etapa. */
fun prepareSpeech(steps: List<Pour>, index: Int): String {
    val upTo = "${formatNumber(steps.cumulativeGramsAt(index))} gramas"
    return when (steps[index].kind) {
        StepKind.POUR -> "Prepare a chaleira. Até $upTo."
        StepKind.STIR -> "Prepare-se para mexer."
        StepKind.FLIP -> "Prepare-se para virar."
        StepKind.PRESS -> "Prepare-se para prensar."
        StepKind.DILUTE -> "Prepare a água para diluir. Até $upTo."
    }
}

private fun goSpeech(steps: List<Pour>, index: Int, prepared: Boolean): String {
    val upTo = "até ${formatNumber(steps.cumulativeGramsAt(index))} gramas"
    return when (steps[index].kind) {
        StepKind.POUR -> if (prepared) "Despeje agora." else "Despeje $upTo."
        StepKind.STIR -> "Mexa agora."
        StepKind.FLIP -> "Vire agora."
        StepKind.PRESS -> "Prense devagar."
        StepKind.DILUTE -> if (prepared) "Dilua agora." else "Dilua $upTo."
    }
}

/**
 * Segundos de antecedência do aviso de uma etapa: a escolhida pela pessoa, ou menos quando a etapa
 * anterior começa em cima (deixa pelo menos 2 s para a instrução anterior).
 */
fun leadBefore(steps: List<Pour>, index: Int, leadSeconds: Int): Int {
    if (index <= 0) return 0
    val gap = steps[index].startSeconds - steps[index - 1].startSeconds
    return minOf(leadSeconds, gap - 2).coerceAtLeast(0)
}

/** Todos os avisos de uma receita com despejos, em ordem. */
fun recipeCues(method: BrewMethod, steps: List<Pour>, targetSeconds: Int?, leadSeconds: Int): List<Cue> = buildList {
    steps.forEachIndexed { i, step ->
        val lead = leadBefore(steps, i, leadSeconds)
        if (lead >= 3) add(Cue(step.startSeconds - lead, CueKind.PREPARE, prepareSpeech(steps, i)))
        for (n in minOf(3, lead) downTo 1) add(Cue(step.startSeconds - n, CueKind.COUNT))
        add(Cue(step.startSeconds, CueKind.GO, goSpeech(steps, i, prepared = lead >= 3)))
    }
    val lastStart = steps.lastOrNull()?.startSeconds ?: 0
    if (targetSeconds != null && targetSeconds > lastStart) {
        add(
            Cue(
                targetSeconds,
                CueKind.TARGET,
                when (method) {
                    BrewMethod.FRENCH_PRESS -> "Hora de pressionar. Quebre a crosta e desça devagar."
                    BrewMethod.AEROPRESS -> "Tempo da receita. Pode parar."
                    else -> "Tempo da receita. Veja se já escorreu."
                },
            ),
        )
    }
}.sortedBy { it.atSeconds }

/** Avisos do espresso: a entrada e a saída da janela de tempo. */
fun espressoCues(yieldGrams: Double?, windowMin: Int, windowMax: Int): List<Cue> = listOf(
    Cue(windowMin, CueKind.GO, yieldGrams?.let { "Na janela. Pare em ${formatNumber(it)} gramas." } ?: "Na janela."),
    Cue(windowMax, CueKind.TARGET, "Fim da janela."),
)

/**
 * Avisos entre [after] (exclusive) e [now]. Se o aparelho engasgou e vários venceram juntos,
 * fica só o último que ainda importa: ninguém quer ouvir instruções atrasadas em fila.
 */
fun dueCues(cues: List<Cue>, after: Int, now: Int): List<Cue> {
    val due = cues.filter { it.atSeconds in (after + 1)..now }
    return if (now - after <= 1) due else due.takeLast(1)
}
