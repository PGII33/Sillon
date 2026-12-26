package sillon

/** [debut] en millisecondes, nul si les paroles ne sont pas calées sur le son. Un [texte] vide est un passage sans voix. */
data class LigneParoles(val debut: Long?, val texte: String)

/** [calees] : chaque ligne a son instant, dans l'ordre. */
data class Paroles(val lignes: List<LigneParoles>, val calees: Boolean) {
    /** La ligne chantée à [position] millisecondes, ou -1 avant la première. */
    fun ligneA(position: Long): Int = if (calees) lignes.indexOfLast { it.debut!! <= position } else -1

    companion object {
        private val INSTANT = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        /** Instant d'un mot, dans certains fichiers. */
        private val MOT = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
        private val INFORMATION = Regex("""^\[(?:(?:ar|al|ti|au|by|re|ve|la|id|tool|length|offset):|#).*]$""", RegexOption.IGNORE_CASE)
        private val DECALAGE = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)

        /** Lit du texte simple ou au format LRC. Null s'il n'y a rien à montrer. */
        fun lire(texte: String): Paroles? {
            val brutes = texte.removePrefix("﻿").lines().map { it.trim() }
            // Positif : les paroles arrivent plus tôt.
            val decalage = brutes.firstNotNullOfOrNull { DECALAGE.find(it) }?.groupValues?.get(1)?.toLongOrNull() ?: 0
            val lignes = brutes.filterNot(INFORMATION::matches)
            val calees = lignes.flatMap { ligne ->
                val instants = generateSequence(INSTANT.matchAt(ligne, 0)) { INSTANT.matchAt(ligne, it.range.last + 1) }.toList()
                val paroles = ligne.drop(instants.lastOrNull()?.let { it.range.last + 1 } ?: 0).replace(MOT, "").replace(Regex("""\s+"""), " ").trim()
                instants.map { i ->
                    val (minutes, secondes, fraction) = i.destructured
                    LigneParoles(maxOf(0, minutes.toLong() * 60_000 + secondes.toLong() * 1000 + fraction.padEnd(3, '0').toLong() - decalage), paroles)
                }
            }.sortedBy { it.debut }
            if (calees.any { it.texte.isNotEmpty() }) return Paroles(calees, true)
            val simples = lignes.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }
            return if (calees.isNotEmpty() || simples.isEmpty()) null else Paroles(simples.map { LigneParoles(null, it) }, false)
        }
    }
}
