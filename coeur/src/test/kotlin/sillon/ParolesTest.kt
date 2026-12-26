package sillon

import kotlin.test.*

class ParolesTest {
    @Test fun `les paroles calées suivent la position, répétitions et passages sans voix compris`() {
        val p = Paroles.lire("\uFEFF[ar:Quelqu'un]\n[00:12.50] Un\n[00:20.00][01:05.1]Refrain\n[00:30.123]\n[00:15.00]<00:15.00> De<00:16.00> ux\n")!!
        assertTrue(p.calees)
        assertEquals(listOf(12_500L to "Un", 15_000L to "De ux", 20_000L to "Refrain", 30_123L to "", 65_100L to "Refrain"), p.lignes.map { it.debut to it.texte })
        assertEquals(listOf(-1, 0, 0, 4), listOf(0L, 12_500L, 14_999L, 500_000L).map(p::ligneA))
    }

    @Test fun `un décalage, un texte simple, rien`() {
        assertEquals(1_500L, Paroles.lire("[offset:+500]\n[00:02.00]Un")!!.lignes.single().debut)
        val simple = Paroles.lire("\nUn\n\n[Refrain]\nDeux\n")!!
        assertFalse(simple.calees); assertEquals(listOf("Un", "", "[Refrain]", "Deux"), simple.lignes.map { it.texte }); assertEquals(-1, simple.ligneA(1_000))
        assertNull(Paroles.lire(" \n[ti:Titre]\n")); assertNull(Paroles.lire("[00:01.00]"))
    }
}
