package com.heitoranglada.coffeeapp.domain

import kotlin.math.roundToLong

/**
 * Recalcula as gramas das etapas para outra dose. Arredonda o que a balança vai marcar (o
 * acumulado) para gramas inteiras, e não cada despejo, para a soma continuar batendo.
 */
fun List<Pour>.scaledBy(factor: Double): List<Pour> {
    if (factor == 1.0) return this
    var before = 0.0
    var beforeScaled = 0.0
    return sortedBy { it.startSeconds }.map { step ->
        if (!step.kind.addsWater) return@map step
        before += step.grams
        val target = (before * factor).roundToLong().toDouble()
        val grams = target - beforeScaled
        beforeScaled = target
        step.copy(grams = grams)
    }
}

/**
 * Preparo livre: transforma o que a balança marcava no fim de cada despejo (acumulado) nas gramas
 * de cada um. Um número que falta, ou menor que o anterior, deixa aquele despejo e o seguinte sem resposta.
 */
fun gramsFromScale(readings: List<Double?>): List<Double?> = readings.mapIndexed { i, reading ->
    val previous = if (i == 0) 0.0 else readings[i - 1]
    if (reading == null || previous == null || reading < previous) null else reading - previous
}

/** O caminho inverso: gramas de cada despejo -> o que a balança marcava. Para no primeiro que falta. */
fun scaleFromGrams(grams: List<Double?>): List<Double?> {
    var total: Double? = 0.0
    return grams.map { g ->
        total = if (g == null) null else total?.plus(g)
        total
    }
}
