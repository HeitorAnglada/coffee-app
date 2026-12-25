package com.heitoranglada.coffeeapp

import androidx.room.Room
import com.heitoranglada.coffeeapp.data.Brew
import com.heitoranglada.coffeeapp.data.CoffeeDatabase
import com.heitoranglada.coffeeapp.data.Recipe
import com.heitoranglada.coffeeapp.data.backup.BackupCounts
import com.heitoranglada.coffeeapp.data.backup.BackupException
import com.heitoranglada.coffeeapp.data.backup.BackupManager
import com.heitoranglada.coffeeapp.data.journal.Bean
import com.heitoranglada.coffeeapp.data.journal.JournalDatabase
import com.heitoranglada.coffeeapp.data.journal.JournalRepository
import com.heitoranglada.coffeeapp.data.journal.PhotoStore
import com.heitoranglada.coffeeapp.domain.BrewMethod
import com.heitoranglada.coffeeapp.domain.Pour
import com.heitoranglada.coffeeapp.domain.StepKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** Guardar uma cópia num aparelho e trazer em outro. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupUiTest {
    private class Phone {
        val context = RuntimeEnvironment.getApplication()
        val coffee = Room.inMemoryDatabaseBuilder(context, CoffeeDatabase::class.java).allowMainThreadQueries().build()
        val journal = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).allowMainThreadQueries().build()
        val photos = PhotoStore(context)
        val backup = BackupManager(context, coffee, journal, photos)
        val diary = JournalRepository(journal, photos)
        suspend fun copy(): ByteArray = ByteArrayOutputStream().also { backup.write(it) }.toByteArray()
    }

    private val old = Phone()
    private val new = Phone()

    @After
    fun tearDown() = listOf(old, new).forEach { it.coffee.close(); it.journal.close() }

    private suspend fun fill(p: Phone) {
        val recipeId = p.coffee.recipeDao().insert(
            Recipe(name = "Minha AeroPress", method = BrewMethod.AEROPRESS, doseGrams = 14.5, pours = listOf(Pour(0, 200.0), Pour(10, 0.0, StepKind.STIR)), inverted = true, createdAt = 5, updatedAt = 5),
        )
        val brew = Brew(recipeId = recipeId, recipeName = "Minha AeroPress", method = BrewMethod.AEROPRESS, coffee = "Santa Inês", rating = 4, notes = "linha 1\n\"aspas\"", brewedAt = 100)
        val brewId = p.coffee.brewDao().insert(brew)
        p.photos.file("foto-1.jpg").apply { parentFile?.mkdirs() }.writeBytes(byteArrayOf(1, 2, 3))
        val beanId = p.diary.saveBean(Bean(name = "Santa Inês", photos = listOf("foto-1.jpg")))
        p.diary.saveNote(brew, brewId, beanId, liked = "doçura", change = "mais fino")
    }

    @Test
    fun copiaVoltaInteiraEmOutroAparelho() = runBlocking {
        fill(old)
        val copy = old.copy()
        // O outro celular já tem coisas, com os mesmos números internos.
        new.coffee.recipeDao().insert(Recipe(name = "Só aqui", method = BrewMethod.V60, createdAt = 9))
        new.coffee.brewDao().insert(Brew(method = BrewMethod.V60, brewedAt = 50))
        // Mesma pasta de fotos nos testes: apaga para simular o aparelho novo.
        new.photos.file("foto-1.jpg").delete()

        assertEquals(BackupCounts(1, 1, 1, 1), new.backup.restore(copy.inputStream()))

        val recipes = new.coffee.recipeDao().observeAll().first()
        assertEquals(setOf("Só aqui", "Minha AeroPress"), recipes.map { it.name }.toSet())
        val aero = recipes.first { it.name == "Minha AeroPress" }
        assertEquals(StepKind.STIR, aero.pours[1].kind)
        assertTrue(aero.inverted)
        val brew = new.coffee.brewDao().observeAll().first().first { it.brewedAt == 100L }
        assertEquals(aero.id, brew.recipeId)
        assertEquals("linha 1\n\"aspas\"", brew.notes)
        val note = new.journal.journalDao().observeNotes().first().single()
        assertEquals(brew.id, note.brewId)
        assertEquals("mais fino", note.change)
        assertEquals(3L, new.photos.file("foto-1.jpg").length())
    }

    @Test
    fun trazerDuasVezesNaoDuplica() = runBlocking {
        fill(old)
        val copy = old.copy()
        new.backup.restore(copy.inputStream())
        assertTrue(new.backup.restore(copy.inputStream()).isEmpty)
        assertTrue(old.backup.restore(copy.inputStream()).isEmpty)
        assertEquals(1, new.coffee.brewDao().observeAll().first().size)
    }

    @Test
    fun arquivoErradoNaoMudaNada() {
        assertThrows(BackupException::class.java) { runBlocking { new.backup.restore("isto não é um zip".byteInputStream()) } }
        assertThrows(BackupException::class.java) {
            runBlocking {
                fill(old)
                val copy = old.copy()
                new.backup.restore(copy.copyOf(copy.size / 3).inputStream())
            }
        }
        runBlocking { assertTrue(new.coffee.recipeDao().observeAll().first().isEmpty()) }
    }
}
