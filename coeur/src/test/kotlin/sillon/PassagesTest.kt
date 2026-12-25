package sillon

import java.io.File
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class PassagesTest {
    private val donnees = createTempDirectory().toFile()
    @AfterTest fun nettoyer() { donnees.deleteRecursively() }
    private val hier = Instant.parse("2026-12-24T17:00:00Z")
    private val passages = Passages(donnees)

    @Test fun `une récolte se relit, la plus récente d'abord`() {
        passages.commencer(hier).apply { noter("a", "A", Resultat.Acquis(File("/m/a.opus"))); finir(BilanRetraits(1, 0, null)) }
        passages.commencer(hier.plusSeconds(60)).apply {
            noter("b", "B", Resultat.Acquis(File("/m/b.opus"), aCompleter = true)); noter("a", "A", Resultat.DejaAcquis(File("/m/a.opus")))
            noter("c", "C", Resultat.Echec("bloquée", definitif = true)); noter("d", "D", Resultat.Ecarte)
            finir(BilanRetraits(1, 2, "quota"))
        }
        val (b, a) = passages.derniers(10)
        assertEquals(listOf(Sort("D", Resultat.Ecarte), Sort("C", Resultat.Echec("bloquée", true)), Sort("B", Resultat.Acquis(File("/m/b.opus"), true))), b.sorts)
        assertEquals(BilanRetraits(1, 2, "quota"), b.retraits)
        assertEquals(hier, a.debut)
        assertEquals(1, passages.derniers(1).size)
    }

    @Test fun `une récolte coupée net garde ce qui est arrivé`() {
        passages.commencer(hier).noter("a", "A", Resultat.Acquis(File("/m/a.opus")))
        assertEquals(1, passages.derniers(1).single().sorts.size)
        assertNull(passages.derniers(1).single().retraits)
    }

    @Test fun `un morceau déplacé est suivi, une panne expliquée`() {
        Journal(File(donnees, "journal.jsonl")).apply { noter(Avancement("a", Etat.ACQUIS, "/m/a.opus")); deplacer("/m/a.opus", "/m/A/a.opus") }
        passages.commencer(hier).apply { noter("a", "A", Resultat.Acquis(File("/m/a.opus"))); echouer("panne") }
        val p = passages.derniers(1).single()
        assertEquals(Resultat.Acquis(File("/m/A/a.opus")), p.sorts.single().resultat)
        assertEquals("panne", p.erreur)
    }

    @Test fun `sans mémoire, l'historique des retraits sert de point de départ`() {
        assertEquals(emptyList(), passages.derniers(10))
        historique(donnees).noter(listOf(Retrait("E", PlaylistSource("PL", "Test"), "a", "A", "/m/a.opus", hier, EtatRetrait.FAIT)))
        assertEquals("A", passages.derniers(10).single().sorts.single().titre)
        // Il reste visible après la première récolte notée.
        passages.commencer(hier.plusSeconds(60)).finir(BilanRetraits(0, 0, null))
        assertEquals(listOf(0, 1), passages.derniers(10).map { it.sorts.size })
    }

    @Test fun `les conseils téléchargés ne chassent pas les vraies récoltes`() {
        passages.commencer(hier).finir(BilanRetraits(0, 0, null))
        repeat(5) { passages.commencer(hier.plusSeconds(60L + it), choisie = true).noter("a", "A", Resultat.Ecarte) }
        assertEquals(listOf(true, true, true, true, true, false), passages.derniers(1).map { it.choisie })
    }
}
