package com.heitoranglada.coffeeapp.ui.brew

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heitoranglada.coffeeapp.data.Recipe
import com.heitoranglada.coffeeapp.domain.BrewMethod
import com.heitoranglada.coffeeapp.domain.StepKind
import com.heitoranglada.coffeeapp.domain.formatDuration
import com.heitoranglada.coffeeapp.domain.formatGrams
import com.heitoranglada.coffeeapp.domain.formatRatio
import com.heitoranglada.coffeeapp.domain.parseDecimal
import com.heitoranglada.coffeeapp.ui.components.BeanRating
import com.heitoranglada.coffeeapp.ui.components.BigPillButton
import com.heitoranglada.coffeeapp.ui.components.BloomSwitch
import com.heitoranglada.coffeeapp.ui.components.CoffeeForm
import com.heitoranglada.coffeeapp.ui.components.Drop
import com.heitoranglada.coffeeapp.ui.components.ErrorSticker
import com.heitoranglada.coffeeapp.ui.components.Eyebrow
import com.heitoranglada.coffeeapp.ui.components.MethodHero
import com.heitoranglada.coffeeapp.ui.components.PillField
import com.heitoranglada.coffeeapp.ui.components.PourEditor
import com.heitoranglada.coffeeapp.ui.components.SectionTitle
import com.heitoranglada.coffeeapp.ui.components.Sheet
import com.heitoranglada.coffeeapp.ui.components.SuggestionRow
import com.heitoranglada.coffeeapp.ui.components.TextAction
import com.heitoranglada.coffeeapp.ui.components.bouncyClick
import com.heitoranglada.coffeeapp.ui.components.enterCascade
import com.heitoranglada.coffeeapp.ui.components.popIn
import com.heitoranglada.coffeeapp.ui.journal.BeanTiles
import com.heitoranglada.coffeeapp.ui.theme.Bloom
import com.heitoranglada.coffeeapp.ui.theme.BloomType
import com.heitoranglada.coffeeapp.ui.theme.palette

@Composable
private fun ReviewHero(state: BrewUiState, eyebrow: String, scroll: androidx.compose.foundation.ScrollState) {
    val p = state.form.method.palette
    MethodHero(state.form.method, scroll = scroll, bottomPadding = 52.dp, topBar = { Eyebrow(eyebrow, color = p.fg.copy(alpha = 0.75f)) }) {
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.enterCascade(0)) {
            Text(formatDuration(state.totalSeconds), style = BloomType.display(76.sp, -0.04f), color = p.fg)
            Text("  Boa!", style = BloomType.display(26.sp, -0.02f), color = p.fg, modifier = Modifier.padding(bottom = 10.dp).popIn(300))
        }
    }
}

/** Preparo livre, primeiro passo: copiar o que a balança marcava no fim de cada despejo. */
@Composable
fun ScaleReview(state: BrewUiState, vm: BrewViewModel, onDiscard: () -> Unit) {
    val form = state.form
    val scroll = rememberScrollState()
    val isAero = form.method == BrewMethod.AEROPRESS
    val steps = form.pours.withIndex().filter { it.value.kind.addsWater }.map { it.value }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll)) {
        ReviewHero(state, "${form.method.label} · preparo livre · ${steps.size} ${if (steps.size == 1) "despejo" else "despejos"}", scroll)
        Sheet {
            Column(Modifier.enterCascade(1)) {
                Text(
                    if (state.byScale) "Quanto a balança marcava?" else "Quanto foi cada despejo?",
                    style = BloomType.display(27.sp),
                    color = Bloom.Ink,
                )
                Text(
                    if (state.byScale) "Digite o número que apareceu no fim de cada despejo. Eu faço a conta." else "Os tempos já estão marcados. Falta só dizer os gramas.",
                    style = BloomType.body,
                    color = Bloom.Body,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (state.byScale) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text("Na balança", style = BloomType.label, color = Bloom.Muted, modifier = Modifier.padding(start = 100.dp).weight(1f))
                        Text("Despejo", style = BloomType.label, color = Bloom.Muted)
                    }
                    steps.forEachIndexed { i, step ->
                        ScaleRow(
                            number = i + 1,
                            time = step.startText,
                            value = state.scaleTexts.getOrElse(i) { "" },
                            poured = parseDecimal(step.gramsText)?.let { (if (i == 0) "" else "+ ") + formatGrams(it) },
                            isLast = i == steps.lastIndex,
                            onChange = { vm.setScale(i, it) },
                            onDone = vm::continueToSave,
                        )
                    }
                }
            } else {
                PourEditor(
                    form.pours,
                    { vm.onFormChange(form.copy(pours = it)) },
                    highlightEmpty = true,
                    stepKinds = if (isAero) StepKind.entries else listOf(StepKind.POUR),
                )
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Bloom.Mustard).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${formatGrams(form.waterGrams)} de água", style = BloomType.display(21.sp, -0.02f), color = Bloom.Ink, modifier = Modifier.weight(1f))
                Text(
                    listOfNotNull(form.dose?.let(::formatGrams), formatRatio(form.dose, form.waterGrams)).joinToString(" · "),
                    style = BloomType.chip.copy(fontSize = 14.sp),
                    color = Bloom.Ink,
                )
            }
            TextAction(
                if (state.byScale) "Prefiro digitar cada despejo separado" else "Prefiro copiar os números da balança",
                { vm.setByScale(!state.byScale) },
                Modifier.align(Alignment.CenterHorizontally),
                color = Bloom.Muted,
            )
            ErrorSticker(state.errors)
            BigPillButton("Continuar", vm::continueToSave)
            TextAction("Descartar", onDiscard, Modifier.align(Alignment.CenterHorizontally), color = Bloom.Muted)
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}

@Composable
private fun ScaleRow(number: Int, time: String, value: String, poured: String?, isLast: Boolean, onChange: (String) -> Unit, onDone: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val empty = value.isBlank()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Drop("$number", fill = if (empty) Bloom.Terra else Bloom.Ink, textColor = if (empty) Bloom.Ink else Bloom.Terra, width = 30.dp, textStyle = BloomType.display(14.sp, 0f))
        Text(time, style = BloomType.chip.copy(fontSize = 15.sp), color = Bloom.Muted, modifier = Modifier.width(44.dp))
        BasicTextField(
            value = value,
            onValueChange = { t -> if (t.length <= 6) onChange(t) },
            singleLine = true,
            textStyle = BloomType.display(24.sp, -0.01f).copy(color = Bloom.Ink),
            cursorBrush = SolidColor(Bloom.Terra),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (isLast) ImeAction.Done else ImeAction.Next),
            keyboardActions = if (isLast) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
            modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = "Balança no despejo $number, em gramas" },
            decorationBox = { inner ->
                Row(
                    Modifier
                        .height(58.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Bloom.White)
                        .border(if (focused) 3.dp else 2.dp, if (focused || empty) Bloom.Terra else Bloom.Line, RoundedCornerShape(50))
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { inner() }
                    Text("g", style = BloomType.chip.copy(fontSize = 14.sp), color = Bloom.Muted)
                }
            },
        )
        Text(poured.orEmpty(), style = BloomType.chip.copy(fontSize = 14.sp), color = Bloom.Body, textAlign = TextAlign.End, modifier = Modifier.width(66.dp))
    }
}

private val changeIdeas = listOf("Mais fino", "Mais grosso", "Mais quente", "Menos quente", "Mais café")

/** Acrescenta ou tira uma ideia pronta do texto "mudaria". */
fun toggleIdea(text: String, idea: String): String {
    val parts = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    val without = parts.filterNot { it.equals(idea, ignoreCase = true) }
    return (if (without.size == parts.size) parts + idea else without).joinToString(", ")
}

/** O preparo saiu como a receita manda (os tempos medidos não contam). */
fun CoffeeForm.matches(r: Recipe): Boolean =
    dose == r.doseGrams && waterTemp == r.waterTempC && grinder.trim() == r.grinder && grindSetting.trim() == r.grindSetting &&
        parsedPours.map { it.kind to it.grams } == r.pours.sortedBy { it.startSeconds }.map { it.kind to it.grams }

/** Dar a nota e salvar. Tudo o mais já vem preenchido e fica recolhido em "Ajustar". */
@Composable
fun QuickReview(state: BrewUiState, vm: BrewViewModel, onNewBean: () -> Unit, onDiscard: () -> Unit) {
    val coffees by vm.coffees.collectAsStateWithLifecycle()
    val grinders by vm.grinders.collectAsStateWithLifecycle()
    val form = state.form
    val onChange = vm::onFormChange
    val scroll = rememberScrollState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val coffeeName = state.selectedBean?.name ?: form.coffee.trim()
    // Um problema para corrigir pode estar num campo recolhido.
    LaunchedEffect(state.errors) { if (state.errors.isNotEmpty()) expanded = true }
    // Decide uma vez: se o campo aparecesse e sumisse enquanto a pessoa digita, ela perderia o foco.
    val askCoffee = rememberSaveable { coffeeName.isBlank() }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll)) {
        ReviewHero(state, listOf(state.recipe?.name ?: "${form.method.label} · preparo livre", coffeeName).filter { it.isNotBlank() }.joinToString(" · "), scroll)
        Sheet {
            SectionTitle("Como ficou?", Modifier.enterCascade(1))
            BeanRating(form.rating, { onChange(form.copy(rating = it)) }, size = 58.dp)

            if (askCoffee) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Qual café?", style = BloomType.display(20.sp, -0.02f), color = Bloom.Ink)
                    if (state.beans.isNotEmpty()) BeanTiles(state.beans, state.selectedBeanId, vm::selectReviewBean, onNewBean)
                    PillField(form.coffee, { onChange(form.copy(coffee = it)) }, placeholder = "Opcional")
                    SuggestionRow(form.coffee, coffees) { onChange(form.copy(coffee = it)) }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Mudaria algo na próxima?", style = BloomType.display(20.sp, -0.02f), color = Bloom.Ink)
                PillField(state.change, vm::setChange, placeholder = "Opcional")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    changeIdeas.forEach { idea ->
                        val on = state.change.split(",").any { it.trim().equals(idea, ignoreCase = true) }
                        Box(
                            Modifier
                                .height(46.dp)
                                .bouncyClick(onClickLabel = idea) { vm.setChange(toggleIdea(state.change, idea)) }
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Bloom.Ink else Bloom.Cream)
                                .border(2.dp, Bloom.Ink, RoundedCornerShape(50))
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(idea, style = BloomType.chip.copy(fontSize = 14.sp), color = if (on) Bloom.Cream else Bloom.Ink) }
                    }
                }
                AnimatedVisibility(state.change.isNotBlank(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Text(
                        if (coffeeName.isNotBlank()) "Eu te lembro disso no próximo preparo com o $coffeeName." else "Diga qual café usou para eu te lembrar disso na próxima xícara.",
                        style = BloomType.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Bloom.Ink,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Bloom.Mustard).padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            AdjustCard(state, expanded, { expanded = !expanded }) {
                if (!state.isGuided) {
                    TextAction("Voltar aos números da balança", vm::backToScale)
                }
                Text("Despejos", style = BloomType.label, color = Bloom.Muted)
                PourEditor(
                    form.pours,
                    { onChange(form.copy(pours = it)) },
                    highlightEmpty = true,
                    stepKinds = if (form.method == BrewMethod.AEROPRESS) StepKind.entries else listOf(StepKind.POUR),
                )
                if (!askCoffee) {
                    if (state.beans.isNotEmpty()) BeanTiles(state.beans, state.selectedBeanId, vm::selectReviewBean, onNewBean)
                    PillField(form.coffee, { onChange(form.copy(coffee = it)) }, label = "Café", placeholder = "Qual café?")
                    SuggestionRow(form.coffee, coffees) { onChange(form.copy(coffee = it)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillField(form.doseText, { onChange(form.copy(doseText = it)) }, Modifier.weight(1f), label = "Dose", placeholder = "15", suffix = "g", keyboardType = KeyboardType.Decimal)
                    PillField(form.waterTempText, { onChange(form.copy(waterTempText = it)) }, Modifier.weight(1f), label = "Temperatura", placeholder = "93", suffix = "°C", keyboardType = KeyboardType.Number)
                    PillField(form.timeText, { onChange(form.copy(timeText = it)) }, Modifier.weight(1f), label = "Tempo", placeholder = "3:00")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillField(form.grinder, { onChange(form.copy(grinder = it)) }, Modifier.weight(1.4f), label = "Moedor", placeholder = "Moedor")
                    PillField(form.grindSetting, { onChange(form.copy(grindSetting = it)) }, Modifier.weight(1f), label = "Moagem", placeholder = "24 cliques")
                }
                SuggestionRow(form.grinder, grinders) { onChange(form.copy(grinder = it)) }
                PillField(state.liked, vm::setLiked, label = "O que eu gostei", placeholder = "Doçura, corpo, acidez…", singleLine = false)
                PillField(form.notes, { onChange(form.copy(notes = it)) }, label = "Outras notas", placeholder = "Água, filtro, xícara…", singleLine = false)
                if (state.isGuided) SaveAsRecipe(state, vm)
            }
            // No preparo livre, guardar a receita é parte do caminho principal.
            if (!state.isGuided) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Bloom.Mustard).padding(horizontal = 18.dp, vertical = 14.dp)) { SaveAsRecipe(state, vm) }
            }

            ErrorSticker(state.errors)
            BigPillButton("Salvar no diário", vm::save)
            TextAction("Descartar", onDiscard, Modifier.align(Alignment.CenterHorizontally), color = Bloom.Muted)
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
}

@Composable
private fun SaveAsRecipe(state: BrewUiState, vm: BrewViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.isGuided) "Salvar como nova receita" else "Virar receita também",
                style = BloomType.display(18.sp, -0.01f),
                color = Bloom.Ink,
                modifier = Modifier.weight(1f),
            )
            BloomSwitch(state.saveAsRecipe, vm::setSaveAsRecipe)
        }
        AnimatedVisibility(state.saveAsRecipe, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            PillField(state.form.name, { vm.onFormChange(state.form.copy(name = it)) }, placeholder = "Nome da receita")
        }
    }
}

/** Resumo do preparo numa linha; abre para corrigir qualquer coisa. */
@Composable
private fun AdjustCard(state: BrewUiState, expanded: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    val form = state.form
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, spring(dampingRatio = 0.6f), label = "arrow")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Bloom.Sand)
            .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 400f)),
    ) {
        Row(
            Modifier.fillMaxWidth().bouncyClick(pressedScale = 0.98f, onClickLabel = "Ajustar", onClick = onToggle).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        state.recipe == null -> "Este preparo"
                        form.matches(state.recipe) -> "Igual à receita"
                        else -> "Receita com ajustes"
                    },
                    style = BloomType.display(17.sp, -0.01f),
                    color = Bloom.Ink,
                )
                Text(
                    listOfNotNull(
                        form.dose?.let(::formatGrams),
                        formatGrams(form.waterGrams),
                        form.grindSetting.trim().ifBlank { null },
                        form.waterTemp?.let { "$it °C" },
                    ).joinToString(" · "),
                    style = BloomType.bodySmall.copy(fontSize = 14.sp),
                    color = Bloom.Body,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Text(if (expanded) "Fechar" else "Ajustar", style = BloomType.chip.copy(fontSize = 14.sp), color = Bloom.Ink)
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Bloom.Ink, modifier = Modifier.padding(start = 6.dp).rotate(arrow))
        }
        if (expanded) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
        }
    }
}
