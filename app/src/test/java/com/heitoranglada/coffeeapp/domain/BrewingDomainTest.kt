package com.heitoranglada.coffeeapp.domain

import com.heitoranglada.coffeeapp.brewing.BrewSession
import com.heitoranglada.coffeeapp.brewing.BrewTimer
import com.heitoranglada.coffeeapp.brewing.brewNotificationText
import com.heitoranglada.coffeeapp.data.Recipe
import com.heitoranglada.coffeeapp.data.withDose
import com.heitoranglada.coffeeapp.ui.brew.scaleErrors
import com.heitoranglada.coffeeapp.ui.brew.toggleIdea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dose ajustável, avisos, "Segurar 10 s" e a conta da balança. */
class BrewingDomainTest {
    private val pours = listOf(Pour(0, 45.0), Pour(45, 105.0), Pour(75, 100.0))
    private val recipe = Recipe(name = "V60", method = BrewMethod.V60, doseGrams = 15.0, pours = pours, targetTimeSeconds = 180)

    @Test
    fun outraDoseMantemAProporcaoEOAcumuladoInteiro() {
        val r = recipe.withDose(20.0)
        assertEquals(20.0, r.doseGrams!!, 0.0)
        assertEquals(listOf(60.0, 200.0, 333.0), r.pours.indices.map { r.pours.cumulativeGramsAt(it) })
        assertEquals(pours.map { it.startSeconds }, r.pours.map { it.startSeconds })
        assertEquals(recipe, recipe.withDose(null))
    }

    @Test
    fun balancaViraGramasDeCadaDespejo() {
        assertEquals(listOf(45.0, 105.0, 100.0), gramsFromScale(listOf(45.0, 150.0, 250.0)))
        assertEquals(listOf(45.0, null, null), gramsFromScale(listOf(45.0, null, 250.0)))
        assertEquals(listOf(45.0, 150.0, 250.0), scaleFromGrams(listOf(45.0, 105.0, 100.0)))
        assertTrue(scaleErrors(listOf("45", "150", "250")).isEmpty())
        assertEquals(1, scaleErrors(listOf("45", "", "250")).size)
        assertEquals(1, scaleErrors(listOf("45", "40")).size)
    }

    @Test
    fun avisosDizemAteQuantoEContam() {
        val cues = recipeCues(BrewMethod.V60, pours, 180, 5)
        assertEquals("Despeje até 45 gramas.", cues.first().speech)
        val second = cues.filter { it.atSeconds in 40..45 }
        assertEquals(listOf(40, 42, 43, 44, 45), second.map { it.atSeconds })
        assertEquals("Prepare a chaleira. Até 150 gramas.", second.first().speech)
        assertEquals("Despeje agora.", second.last().speech)
        assertEquals(CueKind.TARGET, cues.last().kind)
        assertEquals(180, cues.last().atSeconds)
    }

    @Test
    fun etapasColadasEncurtamOAviso() {
        val close = listOf(Pour(0, 45.0), Pour(4, 0.0, StepKind.STIR), Pour(5, 0.0, StepKind.FLIP))
        assertEquals(2, leadBefore(close, 1, 10))
        assertEquals(0, leadBefore(close, 2, 10))
    }

    @Test
    fun avisosAtrasadosNaoSeAcumulam() {
        val cues = recipeCues(BrewMethod.V60, pours, 180, 5)
        assertEquals(1, dueCues(cues, 39, 40).size)
        assertEquals(listOf(45), dueCues(cues, 39, 47).map { it.atSeconds })
        assertTrue(dueCues(cues, 45, 60).isEmpty())
    }

    private var now = 1_000L
    private fun running() = BrewTimer { now }.also {
        it.start(BrewSession(startedAt = 0, recipeId = 1, steps = pours, targetSeconds = 180))
    }

    @Test
    fun segurarAtrasaSoOQueFaltaEDaParaDesfazer() {
        val timer = running()
        now += 50_000
        timer.hold()
        assertEquals(listOf(0, 45, 85), timer.session.value!!.steps.map { it.startSeconds })
        assertEquals(190, timer.session.value!!.targetSeconds)
        now += 2_000
        timer.undoHold()
        assertEquals(listOf(0, 45, 75), timer.session.value!!.steps.map { it.startSeconds })
        assertEquals(180, timer.session.value!!.targetSeconds)
        assertTrue(timer.session.value!!.holds.isEmpty())
        // Sem nada segurado, desfazer não muda nada.
        timer.undoHold()
        assertEquals(75, timer.session.value!!.steps[2].startSeconds)
    }

    @Test
    fun desfazerDepoisDaHoraNaoJogaODespejoParaOPassado() {
        val timer = running()
        now += 70_000
        timer.hold()
        now += 10_000
        timer.undoHold()
        assertEquals(81, timer.session.value!!.steps[2].startSeconds)
    }

    @Test
    fun timerParadoGuardaOTempoEIgnoraOResto() {
        val timer = running()
        val id = timer.session.value!!.startedAt
        now += 178_000
        timer.stop()
        now += 60_000
        timer.hold()
        assertEquals(178_000, timer.elapsedMs())
        assertTrue(timer.session.value!!.holds.isEmpty())
        timer.clear(id + 1)
        assertFalse(timer.session.value == null)
        timer.clear(id)
        assertNull(timer.session.value)
    }

    @Test
    fun notificacaoDizOAgoraEOProximo() {
        val s = BrewSession(startedAt = 0, recipeId = 1, steps = pours, targetSeconds = 180)
        val t = brewNotificationText(s, 50)
        assertEquals("Despeje até 150 g", t.title)
        assertEquals("Próximo em 0:25: despeje até 250 g", t.text)
        assertTrue(t.canHold)
        assertFalse(brewNotificationText(s, 185).canHold)
        assertEquals("Pronto em 2:58", brewNotificationText(s.copy(stoppedMs = 178_000), 178).title)
    }

    @Test
    fun ideiasEntramESaemDoTexto() {
        assertEquals("Mais fino", toggleIdea("", "Mais fino"))
        assertEquals("menos água, Mais fino", toggleIdea("menos água", "Mais fino"))
        assertEquals("menos água", toggleIdea("menos água, Mais fino", "Mais fino"))
    }
}
