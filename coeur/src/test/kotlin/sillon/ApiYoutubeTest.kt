package sillon

import kotlin.test.*

class ApiYoutubeTest {
    @Test fun `toutes les entrées sont lues, au-delà de 50`() {
        FauxServeur { chemin, p, autorisation ->
            assertEquals("/playlistItems", chemin)
            assertEquals("Bearer J", autorisation)
            val debut = p["pageToken"]?.toInt() ?: 0
            val elements = (debut until minOf(debut + 50, 120)).joinToString(",") {
                """{"id":"E$it","snippet":{"title":"T$it"},"contentDetails":{"videoId":"V$it"}}"""
            }
            val suite = if (debut + 50 < 120) """"nextPageToken":"${debut + 50}",""" else ""
            200 to """{$suite"items":[$elements]}"""
        }.use { serveur ->
            val entrees = ApiYoutube(serveur.url) { "J" }.entrees("PL")
            assertEquals(120, entrees.size)
            assertEquals(Entree("E119", "V119", "T119"), entrees.last())
        }
    }

    @Test fun `mes playlists donnent titre et taille`() {
        FauxServeur { _, _, _ -> 200 to """{"items":[{"id":"PL","snippet":{"title":"Été"},"contentDetails":{"itemCount":7}}]}""" }.use {
            assertEquals(listOf(Playlist("PL", "Été", 7)), ApiYoutube(it.url) { "J" }.miennes())
        }
    }

    @Test fun `les refus connus ont un message clair`() {
        var raison = "quotaExceeded"
        FauxServeur { _, _, _ -> 403 to """{"error":{"errors":[{"reason":"$raison"}]}}""" }.use {
            val api = ApiYoutube(it.url) { "J" }
            assertFailsWith<QuotaEpuise> { api.miennes() }
            raison = "accessNotConfigured"
            assertContains(assertFailsWith<ErreurYoutube> { api.miennes() }.message!!, "pas activée")
        }
    }

    @Test fun `retirer une entrée déjà absente n'est pas une erreur`() {
        var reponse = 204 to ""
        FauxServeur { chemin, p, _ -> assertEquals("/playlistItems" to "E1", chemin to p["id"]); reponse }.use {
            val api = ApiYoutube(it.url) { "J" }
            api.retirer("E1")
            reponse = 404 to """{"error":{"errors":[{"reason":"playlistItemNotFound"}]}}"""
            api.retirer("E1")
            reponse = 403 to """{"error":{"errors":[{"reason":"quotaExceeded"}]}}"""
            assertFailsWith<QuotaEpuise> { api.retirer("E1") }
        }
    }

    @Test fun `ajouter rend la nouvelle entrée`() {
        FauxServeur { _, p, _ -> assertEquals("snippet", p["part"]); 200 to """{"id":"E9"}""" }.use {
            assertEquals("E9", ApiYoutube(it.url) { "J" }.ajouter("PL", "V"))
        }
    }

    @Test fun `seules les musiques aimées sont gardées`() {
        FauxServeur { chemin, p, _ ->
            assertEquals("/videos" to "like", chemin to p["myRating"])
            fun v(id: String, categorie: String, sujet: String = "") =
                """{"id":"$id","snippet":{"title":"T$id","channelTitle":"C","categoryId":"$categorie"},"contentDetails":{"duration":"PT3M20S"},"topicDetails":{"topicCategories":[$sujet]}}"""
            200 to """{"items":[${v("a", "10")},${v("b", "22")},${v("c", "24", "\"https://en.wikipedia.org/wiki/Pop_music\"")}]}"""
        }.use { assertEquals(listOf(Video("a", "Ta", "C", 200), Video("c", "Tc", "C", 200)), ApiYoutube(it.url) { "J" }.aimees()) }
    }
}
