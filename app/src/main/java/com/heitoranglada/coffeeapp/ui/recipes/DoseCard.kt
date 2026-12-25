package com.heitoranglada.coffeeapp.ui.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.heitoranglada.coffeeapp.data.Recipe
import com.heitoranglada.coffeeapp.data.waterGrams
import com.heitoranglada.coffeeapp.domain.CalcState
import com.heitoranglada.coffeeapp.domain.formatDuration
import com.heitoranglada.coffeeapp.domain.formatGrams
import com.heitoranglada.coffeeapp.domain.formatNumber
import com.heitoranglada.coffeeapp.domain.formatRatio
import com.heitoranglada.coffeeapp.domain.parseDecimal
import com.heitoranglada.coffeeapp.ui.components.CircleIconButton
import com.heitoranglada.coffeeapp.ui.components.Eyebrow
import com.heitoranglada.coffeeapp.ui.components.TextAction
import com.heitoranglada.coffeeapp.ui.components.windowMax
import com.heitoranglada.coffeeapp.ui.components.windowMin
import com.heitoranglada.coffeeapp.ui.components.windowText
import com.heitoranglada.coffeeapp.ui.theme.Bloom
import com.heitoranglada.coffeeapp.ui.theme.BloomType

const val MAX_DOSE = 200.0

/**
 * "Café de hoje": muda a dose só deste preparo e a receita inteira acompanha. A receita guardada
 * não muda. [shown] já é a receita na dose escolhida.
 */
@Composable
fun DoseCard(original: Recipe, shown: Recipe, onDose: (Double?) -> Unit, modifier: Modifier = Modifier) {
    val base = original.doseGrams ?: return
    val dose = shown.doseGrams ?: base
    val focusManager = LocalFocusManager.current
    // Enquanto digita, guarda o texto cru (pode estar vazio ou incompleto).
    var typing by remember { mutableStateOf<String?>(null) }
    val step = if (original.method.isEspresso) 0.5 else 1.0
    fun choose(value: Double) {
        typing = null
        focusManager.clearFocus()
        val v = value.coerceIn(step, MAX_DOSE)
        onDose(v.takeIf { it != base })
    }
    // No espresso o cabeçalho já é escuro: o cartão fica um tom acima.
    val background = if (original.method.isEspresso) lerp(Bloom.Ink, Bloom.Cream, 0.14f) else Bloom.Ink
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(background).padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Eyebrow("Café de hoje", color = Bloom.Peach)
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicTextField(
                        value = typing ?: formatNumber(dose),
                        onValueChange = { t ->
                            if (t.length <= 5) {
                                typing = t
                                // Apagou tudo: volta à dose da receita até digitar outra.
                                if (t.isBlank()) onDose(null)
                                parseDecimal(t)?.takeIf { it > 0 && it <= MAX_DOSE }?.let { v -> onDose(v.takeIf { it != base }) }
                            }
                        },
                        singleLine = true,
                        textStyle = BloomType.display(46.sp).copy(color = Bloom.Cream),
                        cursorBrush = SolidColor(Bloom.Terra),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                        modifier = Modifier
                            .width(IntrinsicSize.Min)
                            .widthIn(min = 28.dp)
                            .onFocusChanged { if (!it.isFocused) typing = null }
                            .semantics { contentDescription = "Dose de café, em gramas" },
                    )
                    Text(" g", style = BloomType.display(24.sp, 0f), color = Bloom.Cream, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
            CircleIconButton(Icons.Filled.Remove, "Menos café", { choose(CalcState.stepFrom(dose, step, up = false)) }, background = Bloom.Cream.copy(alpha = 0.16f), contentColor = Bloom.Cream, size = 56.dp)
            CircleIconButton(Icons.Filled.Add, "Mais café", { choose(CalcState.stepFrom(dose, step, up = true)) }, background = Bloom.Mustard, size = 56.dp)
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (shown.method.isEspresso) {
                    listOfNotNull(shown.yieldGrams?.let { "${formatGrams(it)} na xícara" }, formatRatio(dose, shown.yieldGrams), windowText(shown.windowMin, shown.windowMax))
                } else {
                    listOfNotNull("${formatGrams(shown.waterGrams)} de água".takeIf { shown.waterGrams > 0 }, formatRatio(dose, shown.waterGrams), shown.targetTimeSeconds?.let(::formatDuration))
                }.joinToString(" · "),
                style = BloomType.chip,
                color = Bloom.Cream,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            if (dose != base) {
                TextAction("Voltar aos ${formatGrams(base)}", { typing = null; focusManager.clearFocus(); onDose(null) }, color = Bloom.Mustard)
            } else {
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}

/** A receita foi pensada para outra quantidade: com muito mais (ou menos) café, o tempo muda. */
fun doseHint(original: Double?, chosen: Double?): String? {
    if (original == null || chosen == null || original <= 0) return null
    val k = chosen / original
    return when {
        k >= 1.5 -> "Com bem mais café, a água demora mais para passar. Se passar do tempo, moa um pouco mais grosso."
        k <= 0.67 -> "Com bem menos café, a água passa mais rápido. Se terminar cedo, moa um pouco mais fino."
        else -> null
    }
}
