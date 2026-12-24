package sillon

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class PlaylistsSourcesTest {
    private val dossier = createTempDirectory().toFile()
    private val fichier = File(dossier, "config/sources.tsv")
    private val sources = PlaylistsSources(fichier)

    @AfterTest fun nettoyer() { dossier.deleteRecursively() }

    @Test fun `aucune playlist n'est activée au départ`() {
        assertEquals(emptyList(), sources.toutes())
        assertEquals("Aucune playlist source activée", resumer(sources.toutes()))
    }

    @Test fun `une playlist activée est retrouvée au lancement suivant`() {
        sources.activer(PlaylistSource("PL1", "À télécharger"))
        assertEquals(listOf(PlaylistSource("PL1", "À télécharger")), PlaylistsSources(fichier).toutes())
    }

    @Test fun `activer deux fois met à jour le titre sans doublon`() {
        sources.activer(PlaylistSource("PL1", "Ancien"))
        sources.activer(PlaylistSource("PL1", "Nou\tveau\n"))
        assertEquals(listOf("Nou veau"), sources.toutes().map { it.titre })
    }

    @Test fun `désactiver ne touche pas les autres`() {
        sources.activer(PlaylistSource("PL1", "A"))
        sources.activer(PlaylistSource("PL2", "B"))
        sources.desactiver("PL1")
        assertEquals("1 playlist source : B", resumer(sources.toutes()))
    }
}
