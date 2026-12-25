package com.heitoranglada.coffeeapp.data.backup

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.heitoranglada.coffeeapp.data.CoffeeDatabase
import com.heitoranglada.coffeeapp.data.Recipe
import com.heitoranglada.coffeeapp.data.journal.Bean
import com.heitoranglada.coffeeapp.data.journal.JournalDatabase
import com.heitoranglada.coffeeapp.data.journal.PhotoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.io.IOException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupCounts(val recipes: Int = 0, val brews: Int = 0, val beans: Int = 0, val photos: Int = 0) {
    val isEmpty: Boolean get() = recipes + brews + beans + photos == 0
}

data class BackupReminder(val enabled: Boolean = true, val lastBackupAt: Long? = null)

/**
 * Cópia de segurança: um arquivo .zip com os dados e as fotos, que a pessoa guarda onde quiser.
 * Trazer uma cópia junta com o que já está no aparelho: nada que só exista aqui é apagado.
 */
class BackupManager(
    private val context: Context,
    private val coffee: CoffeeDatabase,
    private val journal: JournalDatabase,
    private val photos: PhotoStore,
) {
    private val prefs = context.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)

    private val _reminder = MutableStateFlow(
        BackupReminder(prefs.getBoolean(KEY_REMIND, true), prefs.getLong(KEY_LAST, 0).takeIf { it > 0 }),
    )
    val reminder: StateFlow<BackupReminder> = _reminder.asStateFlow()

    val counts: Flow<BackupCounts> = combine(
        coffee.recipeDao().observeAll(),
        coffee.brewDao().observeAll(),
        journal.journalDao().observeBeans(),
    ) { recipes, brews, beans -> BackupCounts(recipes.size, brews.size, beans.size, beans.sumOf { it.photos.size }) }

    /** Hora de lembrar da cópia: ligado, há preparos, e um mês desde a última cópia (ou desde o primeiro preparo). */
    val isDue: Flow<Boolean> = combine(_reminder, coffee.brewDao().observeAll()) { r, brews ->
        val since = r.lastBackupAt ?: brews.minOfOrNull { it.brewedAt }
        r.enabled && brews.isNotEmpty() && since != null && System.currentTimeMillis() - since > TimeUnit.DAYS.toMillis(30)
    }

    fun setReminder(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMIND, enabled).apply()
        _reminder.value = _reminder.value.copy(enabled = enabled)
    }

    /** Chamar só quando a cópia foi entregue (a outro app ou a uma pasta). */
    fun markDone() {
        val now = System.currentTimeMillis()
        prefs.edit().putLong(KEY_LAST, now).apply()
        _reminder.value = _reminder.value.copy(lastBackupAt = now)
    }

    fun fileName(): String = "Bloombrew-${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())}.zip"

    /** Gera a cópia num arquivo temporário, pronto para compartilhar. */
    suspend fun createShareable(): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "backup").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, fileName())
        file.outputStream().use { write(it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fotos", file)
    }

    suspend fun writeTo(uri: Uri) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw BackupException("Não consegui gravar nessa pasta.")
        out.use { write(it) }
    }

    suspend fun write(out: OutputStream) {
        val data = BackupData(
            recipes = coffee.recipeDao().observeAll().first(),
            brews = coffee.brewDao().observeAll().first(),
            beans = journal.journalDao().observeBeans().first(),
            notes = journal.journalDao().observeNotes().first(),
        )
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(DATA_FILE))
            zip.write(BackupCodec.encode(data).toByteArray())
            zip.closeEntry()
            data.beans.flatMap { it.photos }.distinct().map(photos::file).filter { it.exists() }.forEach { f ->
                zip.putNextEntry(ZipEntry(PHOTO_DIR + f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Traz uma cópia. Devolve quantos itens novos (ou mais recentes) entraram. */
    suspend fun restore(uri: Uri): BackupCounts = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw BackupException("Não consegui abrir esse arquivo.")
        input.use { restore(it) }
    }

    suspend fun restore(input: InputStream): BackupCounts {
        val temp = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        try {
            // Lê e confere a cópia inteira antes de mexer em qualquer coisa.
            var json: String? = null
            try {
                ZipInputStream(input).use { zip ->
                    generateSequence { zip.nextEntry }.forEach { entry ->
                        val name = entry.name
                        val photo = name.removePrefix(PHOTO_DIR)
                        when {
                            name == DATA_FILE -> json = zip.readBytes().toString(Charsets.UTF_8)
                            name.startsWith(PHOTO_DIR) && BackupCodec.isPhotoName(photo) ->
                                File(temp, photo).outputStream().use { zip.copyTo(it) }
                        }
                    }
                }
            } catch (e: IOException) {
                throw BackupException("A cópia está danificada e não pôde ser lida.")
            }
            val data = BackupCodec.decode(json ?: throw BackupException("Este arquivo não é uma cópia do Bloombrew."))
            return merge(data, temp)
        } finally {
            temp.deleteRecursively()
        }
    }

    private suspend fun merge(data: BackupData, photoDir: File): BackupCounts {
        var newRecipes = 0
        var newBrews = 0
        var newBeans = 0
        val brewIds = HashMap<Long, Long>()

        coffee.withTransaction {
            val recipeDao = coffee.recipeDao()
            val brewDao = coffee.brewDao()
            val recipeIds = HashMap<Long, Long>()
            val hereRecipes = recipeDao.observeAll().first().toMutableList()
            data.recipes.forEach { r ->
                val same = hereRecipes.firstOrNull { it.isSameAs(r) }
                recipeIds[r.id] = when {
                    same == null -> recipeDao.insert(r.copy(id = 0)).also { newRecipes++; hereRecipes += r.copy(id = it) }
                    // A mesma receita, editada depois: vale a mais recente.
                    r.updatedAt > same.updatedAt && r.content() != same.content() -> {
                        recipeDao.update(r.copy(id = same.id))
                        newRecipes++
                        same.id
                    }
                    else -> same.id
                }
            }
            val hereBrews = brewDao.observeAll().first().associateBy { it.brewedAt to it.method }
            data.brews.forEach { b ->
                val same = hereBrews[b.brewedAt to b.method]
                brewIds[b.id] = same?.id
                    ?: brewDao.insert(b.copy(id = 0, recipeId = b.recipeId?.let { recipeIds[it] })).also { newBrews++ }
            }
        }

        // As fotos entram antes dos grãos que apontam para elas.
        var newPhotos = 0
        data.beans.flatMap { it.photos }.distinct().forEach { name ->
            val source = File(photoDir, name)
            val target = photos.file(name)
            if (source.exists() && !target.exists()) {
                source.copyTo(target)
                newPhotos++
            }
        }

        journal.withTransaction {
            val dao = journal.journalDao()
            val beanIds = HashMap<Long, Long>()
            val hereBeans = dao.observeBeans().first().toMutableList()
            data.beans.forEach { b ->
                val same = hereBeans.firstOrNull { it.isSameAs(b) }
                beanIds[b.id] = if (same == null) {
                    dao.insertBean(b.copy(id = 0)).also { newBeans++; hereBeans += b.copy(id = it) }
                } else {
                    val missing = b.photos - same.photos.toSet()
                    if (missing.isNotEmpty()) dao.updateBean(same.copy(photos = same.photos + missing))
                    same.id
                }
            }
            val hereNotes = dao.observeNotes().first().map { it.brewId }.toSet()
            data.notes.forEach { n ->
                val brewId = brewIds[n.brewId] ?: return@forEach
                if (brewId !in hereNotes) dao.upsertNote(n.copy(brewId = brewId, beanId = n.beanId?.let { beanIds[it] }))
            }
        }
        return BackupCounts(newRecipes, newBrews, newBeans, newPhotos)
    }

    /** O que a receita diz, sem os números internos. */
    private fun Recipe.content() = copy(id = 0, createdAt = 0, updatedAt = 0)

    /** Mesma receita: criada no mesmo instante com o mesmo nome, ou igual em tudo (as receitas-modelo). */
    private fun Recipe.isSameAs(o: Recipe) = (createdAt == o.createdAt && name == o.name) || content() == o.content()

    private fun Bean.isSameAs(o: Bean) =
        createdAt == o.createdAt && name == o.name ||
            name.equals(o.name, ignoreCase = true) && roaster.equals(o.roaster, ignoreCase = true) && lot == o.lot && roastDate == o.roastDate

    private companion object {
        const val DATA_FILE = "bloombrew.json"
        const val PHOTO_DIR = "fotos/"
        const val KEY_REMIND = "remind"
        const val KEY_LAST = "last"
    }
}
