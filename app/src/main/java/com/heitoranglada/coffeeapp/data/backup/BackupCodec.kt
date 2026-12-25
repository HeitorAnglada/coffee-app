package com.heitoranglada.coffeeapp.data.backup

import com.heitoranglada.coffeeapp.data.Brew
import com.heitoranglada.coffeeapp.data.Recipe
import com.heitoranglada.coffeeapp.data.journal.Bean
import com.heitoranglada.coffeeapp.data.journal.BrewNote
import com.heitoranglada.coffeeapp.domain.BrewMethod
import com.heitoranglada.coffeeapp.domain.PourCodec
import org.json.JSONArray
import org.json.JSONObject

/** Tudo o que vai na cópia de segurança (menos os arquivos das fotos). */
data class BackupData(
    val recipes: List<Recipe> = emptyList(),
    val brews: List<Brew> = emptyList(),
    val beans: List<Bean> = emptyList(),
    val notes: List<BrewNote> = emptyList(),
)

/** O arquivo não é uma cópia do Bloombrew, está danificado ou é de uma versão mais nova. */
class BackupException(message: String) : Exception(message)

/** Converte os dados de e para o texto JSON da cópia. */
object BackupCodec {
    private const val APP = "bloombrew"
    const val VERSION = 1

    fun encode(data: BackupData): String = JSONObject()
        .put("app", APP)
        .put("version", VERSION)
        .put("recipes", data.recipes.toArray { r ->
            put("id", r.id).put("name", r.name).put("method", r.method.name).put("coffee", r.coffee)
                .put("grinder", r.grinder).put("grindSetting", r.grindSetting).put("doseGrams", r.doseGrams)
                .put("pours", PourCodec.encode(r.pours)).put("waterTempC", r.waterTempC)
                .put("targetTimeSeconds", r.targetTimeSeconds).put("notes", r.notes).put("inverted", r.inverted)
                .put("yieldGrams", r.yieldGrams).put("windowMinSeconds", r.windowMinSeconds)
                .put("windowMaxSeconds", r.windowMaxSeconds).put("preInfusionSeconds", r.preInfusionSeconds)
                .put("createdAt", r.createdAt).put("updatedAt", r.updatedAt)
        })
        .put("brews", data.brews.toArray { b ->
            put("id", b.id).put("recipeId", b.recipeId).put("recipeName", b.recipeName).put("method", b.method.name)
                .put("coffee", b.coffee).put("grinder", b.grinder).put("grindSetting", b.grindSetting)
                .put("doseGrams", b.doseGrams).put("pours", PourCodec.encode(b.pours)).put("waterTempC", b.waterTempC)
                .put("totalTimeSeconds", b.totalTimeSeconds).put("rating", b.rating).put("notes", b.notes)
                .put("yieldGrams", b.yieldGrams).put("shotSeconds", b.shotSeconds).put("brewedAt", b.brewedAt)
        })
        .put("beans", data.beans.toArray { b ->
            put("id", b.id).put("name", b.name).put("roaster", b.roaster).put("origin", b.origin)
                .put("variety", b.variety).put("process", b.process).put("roast", b.roast).put("lot", b.lot)
                .put("roastDate", b.roastDate).put("flavorNotes", b.flavorNotes).put("photos", JSONArray(b.photos))
                .put("createdAt", b.createdAt).put("updatedAt", b.updatedAt)
        })
        .put("notes", data.notes.toArray { n ->
            put("brewId", n.brewId).put("beanId", n.beanId).put("coffee", n.coffee).put("method", n.method.name)
                .put("recipeName", n.recipeName).put("grindSetting", n.grindSetting).put("rating", n.rating)
                .put("liked", n.liked).put("change", n.change).put("createdAt", n.createdAt)
        })
        .toString()

    fun decode(text: String): BackupData {
        val root = runCatching { JSONObject(text) }.getOrNull()
        if (root == null || root.optString("app") != APP) throw BackupException("Este arquivo não é uma cópia do Bloombrew.")
        if (root.optInt("version") > VERSION) throw BackupException("Esta cópia é de uma versão mais nova. Atualize o Bloombrew e tente de novo.")
        return try {
            BackupData(
                recipes = root.items("recipes") {
                    Recipe(
                        id = getLong("id"), name = getString("name"), method = method(), coffee = getString("coffee"),
                        grinder = getString("grinder"), grindSetting = getString("grindSetting"), doseGrams = double("doseGrams"),
                        pours = PourCodec.decode(getString("pours")), waterTempC = int("waterTempC"),
                        targetTimeSeconds = int("targetTimeSeconds"), notes = getString("notes"), inverted = getBoolean("inverted"),
                        yieldGrams = double("yieldGrams"), windowMinSeconds = int("windowMinSeconds"),
                        windowMaxSeconds = int("windowMaxSeconds"), preInfusionSeconds = int("preInfusionSeconds"),
                        createdAt = getLong("createdAt"), updatedAt = getLong("updatedAt"),
                    )
                },
                brews = root.items("brews") {
                    Brew(
                        id = getLong("id"), recipeId = long("recipeId"), recipeName = string("recipeName"), method = method(),
                        coffee = getString("coffee"), grinder = getString("grinder"), grindSetting = getString("grindSetting"),
                        doseGrams = double("doseGrams"), pours = PourCodec.decode(getString("pours")), waterTempC = int("waterTempC"),
                        totalTimeSeconds = getInt("totalTimeSeconds"), rating = int("rating"), notes = getString("notes"),
                        yieldGrams = double("yieldGrams"), shotSeconds = double("shotSeconds"), brewedAt = getLong("brewedAt"),
                    )
                },
                beans = root.items("beans") {
                    val photos = getJSONArray("photos")
                    Bean(
                        id = getLong("id"), name = getString("name"), roaster = getString("roaster"), origin = getString("origin"),
                        variety = getString("variety"), process = getString("process"), roast = getString("roast"), lot = getString("lot"),
                        roastDate = getString("roastDate"), flavorNotes = getString("flavorNotes"),
                        photos = List(photos.length()) { photos.getString(it) }.filter(::isPhotoName),
                        createdAt = getLong("createdAt"), updatedAt = getLong("updatedAt"),
                    )
                },
                notes = root.items("notes") {
                    BrewNote(
                        brewId = getLong("brewId"), beanId = long("beanId"), coffee = getString("coffee"), method = method(),
                        recipeName = string("recipeName"), grindSetting = getString("grindSetting"), rating = int("rating"),
                        liked = getString("liked"), change = getString("change"), createdAt = getLong("createdAt"),
                    )
                },
            )
        } catch (e: Exception) {
            throw BackupException("A cópia está danificada e não pôde ser lida.")
        }
    }

    /** Só nomes simples de foto: um arquivo malicioso não pode escrever fora da pasta de fotos. */
    fun isPhotoName(name: String): Boolean = Regex("[A-Za-z0-9-]{1,64}\\.jpg").matches(name)

    private fun <T> List<T>.toArray(write: JSONObject.(T) -> Unit): JSONArray =
        JSONArray().also { a -> forEach { item -> a.put(JSONObject().apply { write(item) }) } }

    private fun <T> JSONObject.items(key: String, read: JSONObject.() -> T): List<T> =
        getJSONArray(key).let { a -> List(a.length()) { a.getJSONObject(it).read() } }

    private fun JSONObject.method(): BrewMethod = BrewMethod.valueOf(getString("method"))
    private fun JSONObject.int(key: String): Int? = if (has(key)) getInt(key) else null
    private fun JSONObject.long(key: String): Long? = if (has(key)) getLong(key) else null
    private fun JSONObject.double(key: String): Double? = if (has(key)) getDouble(key) else null
    private fun JSONObject.string(key: String): String? = if (has(key)) getString(key) else null
}
