package com.heitoranglada.coffeeapp.data

import com.heitoranglada.coffeeapp.domain.scaledBy
import kotlin.math.roundToLong

/** A mesma receita com outra dose de café: água e rendimento mudam na mesma proporção; os tempos ficam. */
fun Recipe.withDose(dose: Double?): Recipe {
    val original = doseGrams ?: return this
    if (dose == null || dose <= 0 || original <= 0 || dose == original) return this
    val k = dose / original
    return copy(
        doseGrams = dose,
        pours = pours.scaledBy(k),
        yieldGrams = yieldGrams?.let { (it * k).roundToLong().toDouble() },
    )
}
