package sillon

import kotlinx.serialization.json.*
import java.time.Duration

/** Refus ou panne de YouTube. Le message est affichable tel quel. */
open class ErreurYoutube(message: String) : Exception(message)

/** Le quota quotidien de l'API est épuisé : réessayer après minuit, heure du Pacifique. */
class QuotaEpuise : ErreurYoutube("Le quota YouTube du jour est épuisé, réessaie demain")

data class Playlist(val id: String, val titre: String, val taille: Int)

/** Présence d'une vidéo dans une playlist source. [id] désigne cette présence, pas la vidéo. */
data class Entree(val id: String, val video: String, val titre: String)

/** [duree] en secondes. */
data class Video(val id: String, val titre: String, val chaine: String, val duree: Int)

/** Ce que le cœur attend de YouTube. */
interface PlaylistsYoutube {
    fun miennes(): List<Playlist>
    /** Les musiques que l'utilisateur a aimées, la plus récente d'abord. Les autres vidéos aimées sont écartées. */
    fun aimees(): List<Video> = emptyList()
    fun entrees(playlist: String): List<Entree>
    /** Les vidéos visibles parmi [videos] ; celles qui manquent sont privées ou supprimées. */
    fun details(videos: List<String>): Map<String, Video>
    /** Retire une entrée ([Entree.id]). Sans effet si elle n'y est déjà plus. */
    fun retirer(entree: String)
    /** Ajoute une vidéo à la fin d'une playlist et rend l'identifiant de sa nouvelle entrée. */
    fun ajouter(playlist: String, video: String): String
}

class ApiYoutube(
    private val base: String = "https://www.googleapis.com/youtube/v3",
    private val jeton: () -> String,
) : PlaylistsYoutube {
    override fun miennes() = pages("playlists", mapOf("part" to "snippet,contentDetails", "mine" to "true")) {
        Playlist(
            it.texte("id")!!,
            it.objet("snippet")?.texte("title").orEmpty(),
            it.objet("contentDetails")?.texte("itemCount")?.toIntOrNull() ?: 0,
        )
    }

    override fun aimees() = pages("videos", mapOf("part" to "snippet,contentDetails,topicDetails", "myRating" to "like")) { v -> video(v).takeIf { estMusique(v) } }.filterNotNull()

    /** Certains clips sont rangés par leur auteur dans une autre catégorie : le sujet trouvé par YouTube les rattrape. */
    private fun estMusique(v: JsonObject) = v.objet("snippet")?.texte("categoryId") == "10" ||
        (v.objet("topicDetails")?.get("topicCategories") as? JsonArray).orEmpty().any { "music" in it.jsonPrimitive.content.lowercase() }

    private fun video(v: JsonObject): Video {
        val infos = v.objet("snippet")
        return Video(
            v.texte("id")!!, infos?.texte("title").orEmpty(), infos?.texte("channelTitle").orEmpty(),
            v.objet("contentDetails")?.texte("duration")?.let { d -> Duration.parse(d).seconds.toInt() } ?: 0,
        )
    }

    override fun entrees(playlist: String) =
        pages("playlistItems", mapOf("part" to "snippet,contentDetails", "playlistId" to playlist)) {
            Entree(it.texte("id")!!, it.objet("contentDetails")!!.texte("videoId")!!, it.objet("snippet")?.texte("title").orEmpty())
        }

    override fun details(videos: List<String>) = videos.chunked(50).flatMap { lot ->
        pages("videos", mapOf("part" to "snippet,contentDetails", "id" to lot.joinToString(",")), ::video)
    }.associateBy { it.id }

    override fun retirer(entree: String) {
        val reponse = http("$base/playlistItems?" + encoder(mapOf("id" to entree)), jeton = jeton(), methode = "DELETE")
        if (reponse.code !in 200..299 && raison(reponse) != "playlistItemNotFound") throw erreur(reponse)
    }

    override fun ajouter(playlist: String, video: String): String {
        val corps = buildJsonObject {
            putJsonObject("snippet") {
                put("playlistId", playlist)
                putJsonObject("resourceId") { put("kind", "youtube#video"); put("videoId", video) }
            }
        }
        val reponse = http("$base/playlistItems?part=snippet", json = corps, jeton = jeton())
        if (reponse.code !in 200..299) throw erreur(reponse)
        return reponse.json.texte("id")!!
    }

    /** L'API rend 50 éléments au plus : on suit les pages jusqu'à la dernière. */
    private fun <T> pages(ressource: String, parametres: Map<String, String>, lire: (JsonObject) -> T): List<T> = buildList {
        var page: String? = null
        do {
            val suite = page?.let { mapOf("pageToken" to it) }.orEmpty()
            val reponse = http("$base/$ressource?" + encoder(parametres + ("maxResults" to "50") + suite), jeton = jeton())
            if (reponse.code != 200) throw erreur(reponse)
            reponse.json["items"]?.jsonArray?.forEach { add(lire(it.jsonObject)) }
            page = reponse.json.texte("nextPageToken")
        } while (page != null)
    }

    private fun erreur(reponse: ReponseHttp): Exception {
        val raison = raison(reponse)
        return when {
            raison == "quotaExceeded" -> QuotaEpuise()
            raison == "accessNotConfigured" -> ErreurYoutube("YouTube Data API v3 n'est pas activée dans ton projet Google Cloud")
            raison == "videoNotFound" -> ErreurYoutube("Cette vidéo n'existe plus sur YouTube")
            raison == "playlistNotFound" -> ErreurYoutube("Playlist introuvable")
            raison == "channelNotFound" -> ErreurYoutube("Ce compte Google n'a pas de chaîne YouTube")
            reponse.code == 401 -> ConnexionRequise("Google ne reconnaît plus la connexion")
            else -> ErreurYoutube("YouTube a répondu ${reponse.code} (${raison ?: "sans raison"})")
        }
    }

    private fun raison(reponse: ReponseHttp): String? = runCatching {
        reponse.json.objet("error")!!["errors"]!!.jsonArray.first().jsonObject.texte("reason")
    }.getOrNull()
}
