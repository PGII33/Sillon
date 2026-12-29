package sillon.bureau

import sillon.Morceau
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

/** Le lecteur PC, sans carte son ni ffmpeg. */
class LecteurPcTest {
    private val decodes = CopyOnWriteArrayList<Pair<String, Long>>()
    @Volatile private var octets = 0L
    @Volatile private var fermees = 0
    @Volatile private var lent = false
    @Volatile private var retenu = true
    private val lecteur = LecteurPc({
        object : SortieSon {
            override fun ecrire(octets: ByteArray, debut: Int, taille: Int): Int { if (lent) Thread.sleep(2); this@LecteurPcTest.octets += taille; return taille }
            override fun pause(oui: Boolean) {}
            override fun finir() {}
            override fun close() { fermees++ }
        }
    }, { m, depart -> decodes += m.titre to depart; if (m.adresse != null) while (retenu) Thread.sleep(2); Decodage(ByteArrayInputStream(if (m.titre == "illisible") ByteArray(0) else ByteArray(192 * 2_000))) {} })
    private val file = listOf("a", "illisible", "b").map { Morceau(File(it), it, "X", duree = 2) }
    private fun attendre(quoi: () -> Boolean) { val limite = System.currentTimeMillis() + 5_000; while (!quoi()) { check(System.currentTimeMillis() < limite) { "${lecteur.etat.value} $decodes" }; Thread.sleep(2) } }

    @Test fun `la file se joue jusqu'au bout, un fichier illisible est sauté`() {
        lecteur.jouer(file)
        attendre { !lecteur.etat.value.joue }
        assertEquals(listOf("a" to 0L, "illisible" to 0L, "b" to 0L), decodes)
        assertEquals(192L * 4_000, octets); assertEquals(3, fermees)
        assertEquals("b", lecteur.etat.value.courant!!.titre)
        lecteur.basculer(); attendre { decodes.size == 4 }; assertEquals("b", decodes.last().first)
    }

    @Test fun `pause, reprise, saut et fermeture`() {
        lent = true
        lecteur.jouer(file, 2); attendre { lecteur.etat.value.position > 100 }
        lecteur.basculer(); Thread.sleep(50)
        val fige = octets; Thread.sleep(80); assertEquals(fige, octets)
        lecteur.aller(1_500); Thread.sleep(50)
        assertEquals("b" to 1_500L, decodes.last()); assertFalse(lecteur.etat.value.joue); assertEquals(fige, octets, "un saut en pause reste en pause")
        lecteur.basculer(); attendre { octets > fige }
        lecteur.fermer(); assertNull(lecteur.etat.value.courant)
        Thread.sleep(50); val fin = octets; Thread.sleep(50); assertEquals(fin, octets)
    }

    @Test fun `un essai montre qu'il charge, au départ comme après un saut`() {
        lent = true
        lecteur.jouer(listOf(Morceau(File("e"), "e", "X", duree = 200, adresse = "https://exemple")))
        attendre { decodes.size == 1 }; assertTrue(lecteur.etat.value.charge)
        retenu = false; attendre { !lecteur.etat.value.charge && lecteur.etat.value.position > 0 }
        retenu = true; lecteur.aller(90_000); assertTrue(lecteur.etat.value.charge); attendre { decodes.last() == "e" to 90_000L }
        retenu = false; attendre { !lecteur.etat.value.charge && lecteur.etat.value.position > 90_000 }
        lecteur.fermer()
    }

    @Test fun `un essai se charge d'avance, même en pause`() {
        val source = ByteArrayInputStream(ByteArray(192 * 2_000))
        val avance = LecteurPc({
            object : SortieSon {
                override fun ecrire(octets: ByteArray, debut: Int, taille: Int): Int { Thread.sleep(2); return taille }
                override fun pause(oui: Boolean) {}
                override fun finir() {}
                override fun close() {}
            }
        }, { _, _ -> Decodage(source) {} })
        avance.jouer(listOf(Morceau(File("e"), "e", "X", duree = 2, adresse = "https://exemple")))
        avance.basculer()
        val limite = System.currentTimeMillis() + 5_000
        while (source.available() > 0) { check(System.currentTimeMillis() < limite) { "reste ${source.available()}" }; Thread.sleep(2) }
        avance.fermer()
    }

    @Test fun `un essai coupé par le réseau se dit en panne`() {
        retenu = false
        lecteur.jouer(listOf(Morceau(File("e"), "illisible", "X", duree = 200, adresse = "https://exemple")))
        attendre { lecteur.etat.value.erreur != null }; assertFalse(lecteur.etat.value.charge)
        lecteur.aller(100_000); attendre { !lecteur.etat.value.joue }; assertNotNull(lecteur.etat.value.erreur)
    }

    @Test fun `précédent revient d'abord au début`() {
        lent = true
        lecteur.jouer(file, 2); lecteur.precedent()
        attendre { decodes.any { it.first == "illisible" } }
        lecteur.fermer()
    }
}
