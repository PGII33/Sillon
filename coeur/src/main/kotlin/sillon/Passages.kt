package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Une récolte passée. [sorts] : du plus récent au plus ancien, sans les morceaux qui étaient déjà là.
 * [choisie] : pas une vraie récolte, mais des conseils que l'utilisateur a téléchargés.
 * [retraits] nul : elle a été interrompue. [erreur] : pourquoi elle s'est arrêtée avant la fin.
 */
data class Passage(val debut: Instant, val sorts: List<Sort>, val retraits: BilanRetraits? = null, val erreur: String? = null, val choisie: Boolean = false)

/** Mémoire des récoltes, pour montrer ce qui est arrivé même sans personne devant l'écran. Chaque sort est noté dès qu'il est connu. */
internal class Passages(private val donnees: File) {
    private val fichier = File(donnees, "recoltes.jsonl")

    inner class EnCours(debut: Instant, choisie: Boolean) {
        private val lignes = LignesSures(fichier)
        private val id = debut.toString()
        private fun noter(remplir: JsonObjectBuilder.() -> Unit) = synchronized(lignes) {
            lignes.ajouter(listOf(buildJsonObject { put("recolte", id); remplir() }))
        }

        init { noter { if (choisie) put("choisie", true) } }

        fun noter(video: String, titre: String, r: Resultat) {
            if (r is Resultat.DejaAcquis) return
            noter {
                put("video", video); put("titre", titre)
                when (r) {
                    is Resultat.Acquis -> { put("fichier", r.fichier.path); if (r.aCompleter) put("aCompleter", true) }
                    is Resultat.Echec -> { put("raison", r.raison); if (r.definitif) put("definitif", true) }
                    else -> {}
                }
            }
        }
        fun finir(b: BilanRetraits) = noter { put("faits", b.faits); put("manques", b.manques); b.raison?.let { put("motif", it) } }
        fun echouer(raison: String) = noter { put("erreur", raison) }
    }

    fun commencer(debut: Instant = Instant.now(), choisie: Boolean = false) = EnCours(debut, choisie)

    /** De la plus récente à la plus ancienne, au plus [combien] vraies récoltes. Un morceau déplacé par Sillon est suivi grâce au journal. */
    fun derniers(combien: Int): List<Passage> {
        val journal = Journal(File(donnees, "journal.jsonl"))
        fun place(video: String, fichier: String) = File(journal[video]?.fichier ?: fichier)
        if (!donnees.exists()) return emptyList()
        val groupes = LignesSures(fichier).lire { it }.filter { it.texte("recolte") != null }.groupBy { it.texte("recolte")!! }
        val notes = groupes.entries.reversed().prendre(combien) { it.value.none(::choisie) }.map { (debut, lignes) ->
            val fin = lignes.find { it.texte("faits") != null }
            Passage(
                Instant.parse(debut),
                lignes.filter { it.texte("video") != null }.reversed().map { l ->
                    val fichier = l.texte("fichier")
                    val raison = l.texte("raison")
                    Sort(l.texte("titre").orEmpty(), when {
                        fichier != null -> Resultat.Acquis(place(l.texte("video")!!, fichier), l.texte("aCompleter") == "true")
                        raison != null -> Resultat.Echec(raison, l.texte("definitif") == "true")
                        else -> Resultat.Ecarte
                    })
                },
                fin?.let { BilanRetraits(it.texte("faits")!!.toInt(), it.texte("manques")!!.toInt(), it.texte("motif")) },
                lignes.firstNotNullOfOrNull { it.texte("erreur") }, lignes.any(::choisie),
            )
        }
        val vraies = notes.count { !it.choisie }
        if (vraies == combien) return notes
        val premiere = notes.lastOrNull()?.debut
        return notes + anciens(premiere, ::place).take(combien - vraies)
    }

    private fun choisie(ligne: JsonObject) = ligne.texte("choisie") == "true"
    /** S'arrête après [combien] éléments qui comptent. */
    private fun <T> List<T>.prendre(combien: Int, compte: (T) -> Boolean): List<T> { var n = 0; return takeWhile { n < combien && true.also { _ -> if (compte(it)) n++ } } }

    /** Récoltes d'avant cette mémoire : l'historique des retraits en garde la trace, jour par jour. */
    private fun anciens(avant: Instant?, place: (String, String) -> File) = historique(donnees).tous()
        .filter { it.etat != EtatRetrait.PREVU && (avant == null || it.date < avant) }
        .groupBy { it.date.atZone(ZoneId.systemDefault()).toLocalDate() }.toSortedMap().values.reversed().map { jour ->
            Passage(
                jour.maxOf { it.date },
                jour.sortedByDescending { it.date }.distinctBy { it.video }.map { Sort(it.titre, Resultat.Acquis(place(it.video, it.fichier))) },
                BilanRetraits(jour.size, 0, null),
            )
        }
}

/** Une panne, en une phrase à montrer telle quelle. */
fun expliquer(e: Exception): String =
    if (e is java.io.IOException) "Réseau ou fichier inaccessible : ${e.message ?: e.javaClass.simpleName}" else e.message ?: e.javaClass.simpleName
