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
}
