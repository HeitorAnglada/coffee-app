package com.heitoranglada.coffeeapp.ui.brew

import android.os.SystemClock
import com.heitoranglada.coffeeapp.brewing.BrewSession
import com.heitoranglada.coffeeapp.brewing.BrewTimer
import com.heitoranglada.coffeeapp.data.withDose
import com.heitoranglada.coffeeapp.domain.gramsFromScale
import com.heitoranglada.coffeeapp.domain.parseDecimal
import com.heitoranglada.coffeeapp.domain.scaleFromGrams
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.heitoranglada.coffeeapp.data.Brew
import com.heitoranglada.coffeeapp.data.CalculatorStore
import com.heitoranglada.coffeeapp.data.journal.Bean
import com.heitoranglada.coffeeapp.data.journal.BeanReminder
import com.heitoranglada.coffeeapp.data.journal.JournalRepository
import com.heitoranglada.coffeeapp.domain.CalcState
import com.heitoranglada.coffeeapp.data.CoffeeRepository
import com.heitoranglada.coffeeapp.data.Recipe
import com.heitoranglada.coffeeapp.domain.BrewMethod
import com.heitoranglada.coffeeapp.domain.Pour
import com.heitoranglada.coffeeapp.domain.StepKind
import com.heitoranglada.coffeeapp.domain.formatDuration
import com.heitoranglada.coffeeapp.domain.formatNumber
import com.heitoranglada.coffeeapp.ui.components.CoffeeForm
import com.heitoranglada.coffeeapp.ui.components.PourInput
import com.heitoranglada.coffeeapp.ui.components.windowMax
import com.heitoranglada.coffeeapp.ui.components.windowMin
import java.util.Calendar
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class BrewPhase { READY, RUNNING, REVIEW }

/** Depois do preparo livre: primeiro os números da balança, depois a nota. Os outros vão direto para a nota. */
enum class ReviewStep { SCALE, SAVE }

data class BrewUiState(
    val loading: Boolean = true,
    val phase: BrewPhase = BrewPhase.READY,
    /** Receita do preparo guiado; null = preparo livre. */
    val recipe: Recipe? = null,
    /** Método escolhido antes de iniciar um preparo livre. */
    val method: BrewMethod = BrewMethod.V60,
    /** Etapas que a pessoa marcou no preparo livre (só o tempo e o tipo; as gramas vêm no fim). */
    val marks: List<Pour> = emptyList(),
    /** Espresso: tempo do shot com décimos. */
    val shotSeconds: Double = 0.0,
    /** Espresso: shots de hoje com o mesmo método, do mais antigo ao mais novo (calibragem). */
    val todayShots: List<Brew> = emptyList(),
    val totalSeconds: Int = 0,
    /** Etapas e tempo-alvo do preparo guiado, já com os "Segurar 10 s". */
    val steps: List<Pour> = emptyList(),
    val targetSeconds: Int? = null,
    /** Quantas vezes a pessoa segurou a receita neste preparo. */
    val holds: Int = 0,
    val reviewStep: ReviewStep = ReviewStep.SAVE,
    /** O que a balança marcava no fim de cada despejo, como a pessoa digitou. */
    val scaleTexts: List<String> = emptyList(),
    /** false = a pessoa prefere digitar cada despejo separado. */
    val byScale: Boolean = true,
    val form: CoffeeForm = CoffeeForm(),
    val saveAsRecipe: Boolean = false,
    val errors: List<String> = emptyList(),
    /** Id do preparo salvo (evento para navegar). */
    val savedBrewId: Long? = null,
    /** Grãos do diário, para escolher o café. */
    val beans: List<Bean> = emptyList(),
    val selectedBeanId: Long? = null,
    /** Última anotação daquele café, mostrada antes de começar. */
    val reminder: BeanReminder? = null,
    val reminderDismissed: Boolean = false,
    /** Diário da xícara. */
    val liked: String = "",
    val change: String = "",
    /** Conta da calculadora escolhida para este preparo livre. */
    val plan: CalcState? = null,
) {
    val selectedBean: Bean? get() = beans.firstOrNull { it.id == selectedBeanId }

    val isGuided: Boolean get() = recipe != null
    val currentMethod: BrewMethod get() = recipe?.method ?: method
}

/**
 * Controla o timer de extração e o registro do preparo.
 * - Preparo guiado (recipeId != 0): mostra os despejos da receita no tempo certo.
 * - Preparo livre (recipeId == 0): a pessoa marca cada despejo e informa as gramas no final.
 */
class BrewViewModel(
    private val repo: CoffeeRepository,
    private val recipeId: Long,
    private val journal: JournalRepository? = null,
    private val calc: CalculatorStore? = null,
    private val timer: BrewTimer = BrewTimer(SystemClock::elapsedRealtime),
    /** Dose escolhida para a receita (null = a da receita). */
    private val dose: Double? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(BrewUiState())
    val state: StateFlow<BrewUiState> = _state.asStateFlow()

    /** Tempo decorrido em milissegundos, atualizado ~10x por segundo enquanto o timer corre. */
    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    val coffees = repo.observeCoffees().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val grinders = repo.observeGrinders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** O preparo desta tela no [timer] (que pode estar com outro, começado antes). */
    private var sessionId: Long? = null
    private var tickJob: Job? = null

    init {
        viewModelScope.launch {
            val recipe = if (recipeId != 0L) repo.getRecipe(recipeId)?.withDose(dose) else null
            val lastMethod = repo.getLatestBrew()?.method
            _state.update {
                it.copy(loading = false, recipe = recipe, method = recipe?.method ?: lastMethod ?: BrewMethod.V60)
            }
            watchTimer()
            // Café da receita (guiado) ou do último preparo (livre): já vem escolhido, com o lembrete.
            val j = journal ?: return@launch
            val coffee = recipe?.coffee ?: repo.getLatestBrew()?.coffee.orEmpty()
            val bean = j.findBeanByName(coffee)
            if (_state.value.selectedBeanId == null) {
                _state.update { it.copy(selectedBeanId = bean?.id) }
                loadReminder()
            }
        }
        journal?.let { j ->
            viewModelScope.launch { j.observeBeans().collect { list -> _state.update { it.copy(beans = list) } } }
            if (recipeId == 0L) {
                // "Preparar este café" no diário: o preparo livre já começa com o grão escolhido.
                viewModelScope.launch {
                    j.pendingBean.collect { id ->
                        if (id != null) {
                            j.consumePendingBean()
                            if (_state.value.phase == BrewPhase.READY) selectBean(id)
                        }
                    }
                }
            }
        }
        if (recipeId == 0L) {
            calc?.let { c -> viewModelScope.launch { c.plan.collect { p -> _state.update { it.copy(plan = p) } } } }
        }
    }

    /** Busca a última anotação do café escolhido (ou do café da receita). */
    private suspend fun loadReminder() {
        val j = journal ?: return
        val s = _state.value
        val bean = s.selectedBeanId?.let { j.getBean(it) }
        val reminder = when {
            bean != null -> j.reminderFor(bean)
            s.recipe != null -> j.reminderForCoffee(s.recipe.coffee)
            else -> null
        }
        _state.update { it.copy(reminder = reminder, reminderDismissed = false) }
    }

    /** Escolhe o café do preparo (null = nenhum). */
    fun selectBean(beanId: Long?) {
        _state.update { it.copy(selectedBeanId = beanId) }
        viewModelScope.launch { loadReminder() }
    }

    fun dismissReminder() = _state.update { it.copy(reminderDismissed = true) }

    /** Ao salvar: escolher um grão preenche o campo "café". */
    fun selectReviewBean(bean: Bean?) = _state.update { s ->
        s.copy(
            selectedBeanId = bean?.id,
            form = if (bean != null) s.form.copy(coffee = bean.name) else s.form,
            errors = emptyList(),
        )
    }

    fun setLiked(text: String) = _state.update { it.copy(liked = text) }
    fun setChange(text: String) = _state.update { it.copy(change = text) }

    fun clearPlan() {
        calc?.clearPlan()
    }

    fun selectMethod(method: BrewMethod) = _state.update { it.copy(method = method) }

    /** Segue o preparo no timer, que continua fora da tela e pode ser controlado pela notificação. */
    private fun watchTimer() {
        viewModelScope.launch {
            timer.session.collect { session ->
                if (session == null) return@collect
                // Voltou a um preparo já em andamento (o app foi fechado e reaberto).
                if (sessionId == null && _state.value.phase == BrewPhase.READY && session.recipeId == recipeId && session.dose == dose) {
                    sessionId = session.startedAt
                    _state.update { it.copy(phase = BrewPhase.RUNNING, method = session.method) }
                    tick()
                }
                if (session.startedAt != sessionId) return@collect
                _state.update {
                    it.copy(steps = session.steps, targetSeconds = session.targetSeconds, holds = session.holds.size, marks = session.marks)
                }
                if (!session.isRunning && _state.value.phase == BrewPhase.RUNNING) review(session)
            }
        }
    }

    fun start() {
        val s = _state.value
        val recipe = s.recipe
        val method = s.currentMethod
        val session = timer.start(
            BrewSession(
                startedAt = 0,
                recipeId = recipeId,
                dose = dose,
                title = recipe?.name ?: "Preparo livre",
                method = method,
                steps = recipe?.pours.orEmpty().sortedBy { it.startSeconds },
                targetSeconds = recipe?.targetTimeSeconds,
                yieldGrams = recipe?.yieldGrams,
                windowMin = if (method.isEspresso) recipe?.windowMin else null,
                windowMax = if (method.isEspresso) recipe?.windowMax else null,
                // No preparo livre, o primeiro despejo começa junto com o timer (no espresso não há despejos).
                marks = if (s.isGuided || method.isEspresso) emptyList() else listOf(Pour(0, 0.0)),
            ),
        )
        sessionId = session.startedAt
        _elapsedMs.value = 0
        _state.update {
            it.copy(
                phase = BrewPhase.RUNNING,
                steps = session.steps,
                targetSeconds = session.targetSeconds,
                holds = 0,
                marks = session.marks,
                savedBrewId = null,
                errors = emptyList(),
            )
        }
        tick()
    }

    private fun tick() {
        tickJob?.cancel()
        tickJob = viewModelScope.launch {
            while (isActive) {
                _elapsedMs.value = timer.elapsedMs()
                delay(100)
            }
        }
    }

    /** Marca o início de um novo despejo (ignora toques duplos no mesmo segundo). */
    fun markPour() = mark(StepKind.POUR)

    /** Marca uma etapa do preparo livre (despejo, mexer, virar, prensar, diluir). */
    fun mark(kind: StepKind) {
        timer.mark { Pour(it, 0.0, kind) }
        syncMarks()
    }

    fun undoLastPour() {
        timer.undoMark()
        syncMarks()
    }

    private fun syncMarks() {
        val session = timer.session.value ?: return
        if (session.startedAt == sessionId) _state.update { it.copy(marks = session.marks) }
    }

    /** "Segurar 10 s": atrasa o que ainda não começou. */
    fun hold() = timer.hold()
    fun undoHold() = timer.undoHold()

    /** Para o timer e abre o formulário para completar e salvar o preparo. */
    fun finish() {
        timer.stop()
        timer.session.value?.takeIf { it.startedAt == sessionId }?.let(::review)
    }

    private var reviewing: Long? = null

    private fun review(session: BrewSession) {
        // O botão e a notificação podem terminar o mesmo preparo.
        if (reviewing == session.startedAt) return
        reviewing = session.startedAt
        tickJob?.cancel()
        val ms = session.stoppedMs ?: timer.elapsedMs()
        _elapsedMs.value = ms
        val total = (ms / 1000).toInt()
        val shot = ms / 1000.0
        viewModelScope.launch {
            _state.update { it.copy(marks = session.marks, steps = session.steps) }
            val s = _state.value
            val recipe = s.recipe
            val method = s.currentMethod
            val last = repo.getLatestBrew()
            val lastSame = repo.getLatestBrew(method)
            val form = if (recipe != null) {
                CoffeeForm(
                    name = recipe.name,
                    method = recipe.method,
                    coffee = s.selectedBean?.name ?: recipe.coffee,
                    grinder = recipe.grinder,
                    grindSetting = recipe.grindSetting,
                    doseText = recipe.doseGrams?.let(::formatNumber).orEmpty(),
                    pours = session.steps.map(PourInput::from).ifEmpty { listOf(PourInput("0:00", "")) },
                    waterTempText = recipe.waterTempC?.toString().orEmpty(),
                    timeText = formatDuration(total),
                    inverted = recipe.inverted,
                    yieldText = recipe.yieldGrams?.let(::formatNumber).orEmpty(),
                    windowMin = recipe.windowMin,
                    windowMax = recipe.windowMax,
                    preInfusionText = recipe.preInfusionSeconds?.toString().orEmpty(),
                )
            } else if (method.isEspresso) {
                // Espresso livre: repete o último shot (dose, moagem, rendimento) para só ajustar.
                val base = lastSame ?: last
                val dose = lastSame?.doseGrams ?: 18.0
                CoffeeForm(
                    name = "Espresso – meu shot",
                    method = method,
                    coffee = base?.coffee.orEmpty(),
                    grinder = base?.grinder.orEmpty(),
                    grindSetting = lastSame?.grindSetting.orEmpty(),
                    doseText = formatNumber(dose),
                    yieldText = formatNumber(lastSame?.yieldGrams ?: (dose * 2)),
                    pours = emptyList(),
                    waterTempText = lastSame?.waterTempC?.toString().orEmpty(),
                    timeText = formatDuration(total),
                )
            } else {
                // Preenche com o último preparo para poupar digitação (café, moedor, moagem, dose).
                CoffeeForm(
                    name = "${s.method.label} – preparo livre",
                    method = s.method,
                    coffee = s.selectedBean?.name ?: last?.coffee.orEmpty(),
                    grinder = last?.grinder.orEmpty(),
                    grindSetting = last?.grindSetting.orEmpty(),
                    // A dose da calculadora, se a pessoa veio de lá; senão, a do último preparo.
                    doseText = (s.plan?.coffeeGrams ?: (lastSame ?: last?.takeIf { !it.method.isEspresso })?.doseGrams)?.let(::formatNumber).orEmpty(),
                    pours = s.marks.map { PourInput(formatDuration(it.startSeconds), "", it.kind) }.ifEmpty { listOf(PourInput("0:00", "")) },
                    waterTempText = last?.waterTempC?.toString().orEmpty(),
                    timeText = formatDuration(total),
                )
            }
            val todayShots = if (method.isEspresso) repo.brewsSince(startOfToday(), method) else emptyList()
            _state.update {
                it.copy(
                    phase = BrewPhase.REVIEW,
                    totalSeconds = total,
                    shotSeconds = shot,
                    form = form,
                    todayShots = todayShots,
                    reviewStep = if (it.isGuided || method.isEspresso) ReviewStep.SAVE else ReviewStep.SCALE,
                    scaleTexts = form.pours.filter { p -> p.kind.addsWater }.map { "" },
                )
            }
        }
    }

    /** Volta ao início, descartando o preparo atual. */
    fun reset() {
        tickJob?.cancel()
        sessionId?.let(timer::clear)
        sessionId = null
        reviewing = null
        _elapsedMs.value = 0
        _state.update {
            it.copy(
                phase = BrewPhase.READY,
                marks = emptyList(),
                totalSeconds = 0,
                shotSeconds = 0.0,
                todayShots = emptyList(),
                form = CoffeeForm(),
                saveAsRecipe = false,
                errors = emptyList(),
                savedBrewId = null,
                liked = "",
                change = "",
                steps = emptyList(),
                targetSeconds = null,
                holds = 0,
                reviewStep = ReviewStep.SAVE,
                scaleTexts = emptyList(),
            )
        }
        // O lembrete pode ter mudado com o preparo que acabou de ser salvo.
        viewModelScope.launch { loadReminder() }
    }

    fun onFormChange(form: CoffeeForm) = _state.update { s ->
        // Digitar o nome de outro café desfaz a escolha do grão (ou escolhe o grão com aquele nome).
        val beanId = if (form.coffee == s.form.coffee) {
            s.selectedBeanId
        } else {
            s.beans.firstOrNull { it.name.equals(form.coffee.trim(), ignoreCase = true) }?.id
        }
        s.copy(form = form, errors = emptyList(), selectedBeanId = beanId)
    }

    /** O que a balança marcava no fim do despejo [index] (contando só as etapas com água). */
    fun setScale(index: Int, text: String) = _state.update { s ->
        val texts = s.scaleTexts.toMutableList().also { it[index] = text }
        val grams = gramsFromScale(texts.map(::parseDecimal))
        var water = 0
        val pours = s.form.pours.map { p ->
            if (p.kind.addsWater) p.copy(gramsText = grams[water++]?.let(::formatNumber).orEmpty()) else p
        }
        s.copy(scaleTexts = texts, form = s.form.copy(pours = pours), errors = emptyList())
    }

    /** Alterna entre copiar a balança e digitar cada despejo, sem perder o que já foi digitado. */
    fun setByScale(value: Boolean) = _state.update { s ->
        val grams = s.form.pours.filter { it.kind.addsWater }.map { parseDecimal(it.gramsText) }
        s.copy(
            byScale = value,
            scaleTexts = if (value) scaleFromGrams(grams).map { it?.let(::formatNumber).orEmpty() } else s.scaleTexts,
            errors = emptyList(),
        )
    }

    /** Dos números da balança para a nota, se eles estiverem completos. */
    fun continueToSave() = _state.update { s ->
        val errors = if (s.byScale) scaleErrors(s.scaleTexts) else s.form.validate(requireName = false)
        if (errors.isEmpty()) s.copy(reviewStep = ReviewStep.SAVE, errors = emptyList()) else s.copy(errors = errors)
    }

    fun backToScale() = _state.update { it.copy(reviewStep = ReviewStep.SCALE, errors = emptyList()) }

    fun setSaveAsRecipe(value: Boolean) = _state.update { it.copy(saveAsRecipe = value, errors = emptyList()) }

    fun save() {
        val s = _state.value
        val form = s.form
        val errors = form.validate(requireName = s.saveAsRecipe)
        if (errors.isNotEmpty()) {
            _state.update { it.copy(errors = errors) }
            return
        }
        val pours = form.parsedPours
        val brew = Brew(
            recipeId = s.recipe?.id,
            recipeName = s.recipe?.name,
            method = form.method,
            coffee = form.coffee.trim(),
            grinder = form.grinder.trim(),
            grindSetting = form.grindSetting.trim(),
            doseGrams = form.dose,
            pours = pours,
            waterTempC = form.waterTemp,
            totalTimeSeconds = form.timeSeconds ?: s.totalSeconds,
            rating = form.rating,
            notes = form.notes.trim(),
            yieldGrams = if (form.method.isEspresso) form.yieldGrams else null,
            shotSeconds = if (form.method.isEspresso) s.shotSeconds.takeIf { it > 0 } else null,
        )
        viewModelScope.launch {
            val brewId = repo.saveBrew(brew)
            journal?.saveNote(brew, brewId, s.selectedBeanId, s.liked, s.change)
            if (!s.isGuided) calc?.clearPlan()
            if (s.saveAsRecipe) {
                repo.saveRecipe(
                    Recipe(
                        name = form.name.trim(),
                        method = brew.method,
                        coffee = brew.coffee,
                        grinder = brew.grinder,
                        grindSetting = brew.grindSetting,
                        doseGrams = brew.doseGrams,
                        pours = pours,
                        waterTempC = brew.waterTempC,
                        targetTimeSeconds = if (form.method.isEspresso) null else brew.totalTimeSeconds.takeIf { it > 0 },
                        notes = brew.notes,
                        inverted = form.inverted && form.method == BrewMethod.AEROPRESS,
                        yieldGrams = brew.yieldGrams,
                        windowMinSeconds = if (form.method.isEspresso) form.windowMin else null,
                        windowMaxSeconds = if (form.method.isEspresso) form.windowMax else null,
                        preInfusionSeconds = if (form.method.isEspresso) form.preInfusion else null,
                    ),
                )
            }
            _state.update { it.copy(savedBrewId = brewId) }
        }
    }

    /** Chamado pela tela depois de navegar para o preparo salvo. */
    fun onSavedHandled() = reset()
}

/** O que falta (ou está trocado) nos números da balança. */
fun scaleErrors(texts: List<String>): List<String> {
    val readings = texts.map(::parseDecimal)
    return readings.mapIndexedNotNull { i, r ->
        val previous = readings.getOrNull(i - 1)
        when {
            r == null -> "Diga quanto a balança marcava no ${i + 1}º despejo."
            previous != null && r < previous -> "No ${i + 1}º despejo a balança não pode marcar menos que no anterior."
            else -> null
        }
    }
}

/** Meia-noite de hoje, no fuso do aparelho. */
fun startOfToday(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis
