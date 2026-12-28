package sillon.bureau

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.restrictTo
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.versionOption
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.mordant.terminal.YesNoPrompt
import com.github.ajalt.mordant.terminal.prompt
import sillon.*
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun dossier(variable: String, defaut: String) =
    File(System.getenv(variable)?.takeIf { it.isNotBlank() } ?: "${System.getProperty("user.home")}/$defaut", "sillon")

private val espace = Espace(config = dossier("XDG_CONFIG_HOME", ".config"), donnees = dossier("XDG_DATA_HOME", ".local/share"))

internal fun ouvrirNavigateur(url: String) {
    runCatching { ProcessBuilder("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }
        .getOrNull()
}

/** Commande dont les erreurs prévues s'affichent en une phrase, sans trace. */
private abstract class Commande(nom: String, private val aide: String) : CliktCommand(nom) {
    override fun help(context: Context) = aide
    abstract fun executer()
    override fun run() = try {
        executer()
    } catch (e: ConnexionRequise) {
        arreter("${e.message}.\nPour te connecter : sillon connexion")
    } catch (e: ErreurYoutube) {
        arreter("${e.message}.")
    } catch (e: RecolteEnCours) {
        arreter("${e.message}.")
    } catch (e: IOException) {
        arreter("Réseau ou fichier inaccessible : ${e.message ?: e.javaClass.simpleName}")
    }

    protected fun arreter(message: String): Nothing = throw PrintMessage(message, statusCode = 1, printError = true)
}

private class Sillon : CliktCommand("sillon") {
    init { versionOption("${Version.ACTUELLE}", names = setOf("--version")) }
    override fun help(context: Context) = "Récolte des playlists YouTube et complète les métadonnées d'une bibliothèque musicale."
    override fun run() = Unit
}

private class AfficherEtat : Commande("etat", "Affiche les playlists sources activées.") {
    override fun executer() = echo(resumer(espace.sources.toutes()))
}

private class Connexion : Commande("connexion", "Connecte un compte Google par le navigateur.") {
    override fun executer() {
        espace.connexion().connecter { url ->
            echo("Ouvre cette page si le navigateur ne s'ouvre pas :\n$url")
            ouvrirNavigateur(url)
        }
        echo("Compte Google connecté.")
    }
}

private class RelierAcoustId : Commande("acoustid", "Autorise la reconnaissance des morceaux au son (compte AcoustID gratuit).") {
    override fun executer() {
        val approuve = espace.clesAcoustId.relier(appareil = "Sillon") { url, code ->
            echo("Approuve la demande sur cette page, code $code :\n$url")
            ouvrirNavigateur(url)
        }
        echo(if (approuve) "AcoustID est relié." else arreter("La demande n'a pas été approuvée."))
    }
}

private class Playlists : Commande("playlists", "Liste tes playlists YouTube ; [x] marque les playlists sources.") {
    override fun executer() {
        val actives = espace.sources.toutes().map { it.id }.toSet()
        val playlists = espace.youtube().miennes()
        if (playlists.isEmpty()) echo("Ce compte n'a aucune playlist.")
        playlists.forEach { echo("[${if (it.id in actives) "x" else " "}] ${it.id}  ${it.titre} (${it.taille})") }
    }
}

private class Activer : Commande("activer", "Désigne une playlist source, qui sera vidée au fil des récoltes.") {
    val id by argument(help = "Identifiant donné par « sillon playlists »")
    val oui by option("--oui", help = "Ne pas demander de confirmation").flag()
    override fun executer() {
        val playlist = espace.youtube().miennes().find { it.id == id } ?: arreter("Aucune de tes playlists n'a l'identifiant $id.")
        val question = "Chaque récolte retirera de « ${playlist.titre} » (${playlist.taille} vidéos) les morceaux acquis. Activer ?"
        if (!oui && YesNoPrompt(question, terminal, default = false).ask() != true) arreter("Rien n'a été changé.")
        espace.sources.activer(PlaylistSource(playlist.id, playlist.titre))
        echo("« ${playlist.titre} » est une playlist source.")
    }
}

private class Desactiver : Commande("desactiver", "Retire une playlist des playlists sources, sans toucher à son contenu.") {
    val id by argument(help = "Identifiant donné par « sillon playlists »")
    override fun executer() {
        if (espace.sources.toutes().none { it.id == id }) arreter("$id n'est pas une playlist source.")
        espace.sources.desactiver(id)
        echo("Playlist désactivée.")
    }
}

private class ChoisirBibliotheque : Commande("bibliotheque", "Affiche ou choisit le dossier de musique.") {
    val dossier by argument(help = "Dossier existant").optional()
    override fun executer() {
        dossier?.let { if (!espace.choisirBibliotheque(File(it))) arreter("$it n'est pas un dossier où écrire.") }
        echo(espace.bibliotheque?.path ?: "Aucune bibliothèque choisie.")
    }
}

private class Recolter : Commande("recolter", "Télécharge les morceaux des playlists sources, puis les en retire.") {
    val mp3 by option("--mp3", help = "Convertir en MP3 au lieu de garder le format d'origine").flag()
    val paralleles by option("--paralleles", help = "Téléchargements à la fois (3 par défaut)").int().restrictTo(1..8).default(3)
    val reessayer by option("--tout-reessayer", help = "Retenter aussi les vidéos notées indisponibles").flag()
    val oui by option("--oui", help = "Tout télécharger sans poser de question").flag()
    val lrc by option("--lrc", help = "Écrire aussi les paroles dans un fichier .lrc").flag()
    val sansRetrait by option("--sans-retrait", help = "Ne rien retirer des playlists").flag()

    override fun executer() {
        val dossier = espace.bibliotheque
            ?: arreter("Choisis d'abord ton dossier de musique : sillon bibliotheque <dossier>")
        if (!dossier.isDirectory) arreter("La bibliothèque $dossier est introuvable.")
        val actives = espace.sources.toutes()
        if (actives.isEmpty()) arreter("Aucune playlist source. Vois « sillon playlists », puis « sillon activer ».")
        val metadonnees = espace.metadonnees()
        val choix = espace.reglages
        val bilan = Recolte(
            espace.youtube(), YtDlp(), Ffmpeg(), Bibliotheque(dossier), espace.donnees,
            Options(mp3 || choix.mp3, paralleles, reessayer, retirer = !sansRetrait, lrc = lrc || choix.lrc), metadonnees,
        ).lancer(actives, ::demander) { titre, r ->
            when (r) {
                is Resultat.Acquis -> echo("${if (r.aCompleter) "~" else "✓"} $titre → ${r.fichier.relativeTo(dossier)}")
                is Resultat.DejaAcquis -> {}
                Resultat.Ecarte -> echo("- $titre : écarté")
                is Resultat.Echec -> echo("✗ $titre : ${r.raison}")
            }
        }
        val resultats = bilan.resultats.values
        val echecs = resultats.count { it is Resultat.Echec }
        echo(
            "${resultats.count { it is Resultat.Acquis }} acquis, ${resultats.count { it is Resultat.DejaAcquis }} déjà là, " +
                "${resultats.count { it is Resultat.Ecarte }} écartés, $echecs en échec.",
        )
        val aCompleter = resultats.count { it is Resultat.Acquis && it.aCompleter }
        if (aCompleter > 0) echo("$aCompleter à compléter (~) : aucune métadonnée sûre.")
        metadonnees.avis.forEach { echo("Note : $it.") }
        val (retires, manques, raison) = bilan.retraits
        if (retires > 0) echo("$retires retirés de leur playlist. Pour en remettre un : sillon historique")
        if (manques > 0) echo("$manques retraits remis à la prochaine récolte ($raison).")
        if (echecs > 0) throw ProgramResult(2)
    }

    private fun demander(q: Question): Reponse {
        if (oui) return Reponse.TELECHARGER
        val question = when (q) {
            is Question.TropLongue -> "« ${q.video.titre} » dure ${q.video.duree / 60} minutes.\n  t = télécharger, Entrée = laisser"
            is Question.Ressemble -> "« ${q.video.titre} » ressemble à ${q.existant.name}, déjà dans la bibliothèque.\n  t = télécharger quand même, r = retirer de la playlist, Entrée = laisser"
        }
        return when (terminal.prompt(question, default = "", showDefault = false)?.trim()?.lowercase()) {
            "t" -> Reponse.TELECHARGER
            "r" -> if (q is Question.Ressemble) Reponse.RETIRER else Reponse.LAISSER
            else -> Reponse.LAISSER
        }
    }
}

private class AfficherHistorique : Commande("historique", "Liste les entrées retirées des playlists sources.") {
    override fun executer() {
        val retraits = espace.historique().tous()
        if (retraits.isEmpty()) echo("Rien n'a encore été retiré.")
        retraits.forEach {
            val etat = when (it.etat) { EtatRetrait.PREVU -> "en attente"; EtatRetrait.FAIT -> "retiré"; EtatRetrait.REMIS -> "remis" }
            echo("${JOUR.format(it.date)}  ${etat.padEnd(10)}  ${it.video}  ${it.titre} (${it.playlist.titre})")
        }
    }
}

private class Restaurer : Commande("restaurer", "Remet une vidéo à la fin de sa playlist. Les récoltes suivantes l'y laisseront.") {
    val video by argument(help = "Identifiant donné par « sillon historique »")
    override fun executer() {
        val remis = avecVerrou(espace.donnees) { espace.historique().remettre(video, espace.youtube()) }
        if (remis.isEmpty()) arreter("Aucun retrait à annuler pour $video.")
        remis.distinctBy { it.playlist.id }.forEach { echo("« ${it.titre} » est de retour dans « ${it.playlist.titre} ».") }
    }
}

private class Exclure : Commande("exclure", "Ignore un dossier de la bibliothèque pendant les scans. Sans dossier : liste les exclus.") {
    val dossier by argument(help = "Dossier de la bibliothèque").optional()
    val reprendre by option("--reprendre", help = "Ne plus ignorer ce dossier").flag()
    override fun executer() {
        dossier?.let {
            val racine = espace.bibliotheque ?: arreter("Choisis d'abord ton dossier de musique : sillon bibliotheque <dossier>")
            val choisi = File(it).let { f -> if (f.isAbsolute) f else File(racine, it) }.normalize()
            if (!choisi.startsWith(racine) || choisi == racine) arreter("$choisi n'est pas dans la bibliothèque.")
            val chemin = choisi.relativeTo(racine).path
            if (!reprendre && !choisi.isDirectory) arreter("$choisi est introuvable.")
            espace.exclusions = if (reprendre) espace.exclusions - chemin else espace.exclusions + chemin
        }
        echo(espace.exclusions.joinToString("\n").ifEmpty { "Aucun dossier exclu." })
    }
}

private class Scanner : Commande("scanner", "Cherche les métadonnées manquantes de la bibliothèque. Ne modifie aucun fichier.") {
    override fun executer() {
        val dossier = espace.bibliotheque ?: arreter("Choisis d'abord ton dossier de musique : sillon bibliotheque <dossier>")
        if (!dossier.isDirectory) arreter("La bibliothèque $dossier est introuvable.")
        val metadonnees = espace.metadonnees()
        val propositions = espace.propositions()
        val bilan = avecVerrou(espace.donnees) {
            Scan(Bibliotheque(dossier), espace.exclusions, Ffmpeg(), metadonnees, propositions).lancer { fait, total, p ->
                echo("[$fait/$total] ${p.fichier.relativeTo(dossier)} : ${p.note ?: p.changements.joinToString { it.champ.nom.lowercase() }.ifEmpty { "complet" }}")
            }
        }
        val attente = propositions.enAttente()
        echo("${bilan.lus} lus, ${bilan.inchanges} inchangés. ${attente.count { it.sure }} propositions sûres, ${attente.count { !it.sure }} douteuses : sillon propositions")
        val faux = propositions.connus().count { it.cible != null }
        if (faux > 0) echo("$faux fichiers ont une extension fausse ou peu lisible : sillon reparer")
        propositions.doublons().count { it !in espace.doublonsIgnores }.let { if (it > 0) echo("$it morceaux semblent en double : sillon doublons") }
        metadonnees.avis.forEach { echo("Note : $it.") }
    }
}

private class AfficherPropositions : Commande("propositions", "Montre l'avant et l'après de chaque proposition. [x] : coché d'avance.") {
    override fun executer() {
        val attente = espace.propositions().enAttente()
        if (attente.isEmpty()) echo("Rien à proposer. Pour chercher : sillon scanner")
        attente.sortedBy { !it.sure }.forEach { echo(decrire(it)) }
    }
}

private fun chemin(f: File) = espace.bibliotheque?.let { f.relativeToOrSelf(it) } ?: f

private fun decrire(p: Proposition): String {
    fun court(texte: String) = texte.lineSequence().first().let { if (it.length > 60 || '\n' in texte) it.take(60) + "…" else it }
    return "\n${if (p.sure) "Sûre" else "Douteuse"} : ${chemin(p.fichier)}" + p.changements.joinToString("") { c ->
        val apres = if (c.champ == Champ.POCHETTE) "image trouvée" else court(c.apres)
        "\n  [${if (p.coche(c)) "x" else " "}] ${c.champ.nom} : ${c.avant?.let { "${court(it)} → " }.orEmpty()}$apres"
    }
}

private class Appliquer : Commande("appliquer", "Écrit les propositions validées, une par une ou toutes les sûres. Annulable pendant 90 jours.") {
    val sures by option("--sures", help = "Appliquer sans question ce qui est coché dans les propositions sûres").flag()
    val tout by option("--tout", help = "Tout appliquer sans question, même le douteux et les corrections").flag()
    override fun executer() {
        val dossier = espace.bibliotheque ?: arreter("Choisis d'abord ton dossier de musique : sillon bibliotheque <dossier>")
        avecVerrou(espace.donnees) {
            val propositions = espace.propositions()
            val retouches = espace.retouches(Bibliotheque(dossier), Ffmpeg(), propositions)
            var faites = 0
            fun ecrire(p: Proposition, changements: List<Changement>, garderReste: Boolean = false) = try {
                retouches.appliquer(p, changements, garderReste); faites++
                echo("✓ ${chemin(p.fichier)}")
            } catch (e: RetoucheRefusee) { echo("✗ ${e.message}") } catch (e: IOException) { echo("✗ ${e.message}") }

            for (p in propositions.enAttente().sortedBy { !it.sure }) {
                if (tout) { if (p.applicable) ecrire(p, p.changements); continue }
                val coches = p.changements.filter(p::coche)
                if (sures) { if (coches.isNotEmpty()) ecrire(p, coches, garderReste = true); continue }
                echo(decrire(p))
                val choix = if (coches.isEmpty()) "t = tout appliquer" else "c = ce qui est coché, t = tout"
                when (terminal.prompt("$choix, i = ignorer ce morceau, q = arrêter, Entrée = plus tard", default = "", showDefault = false)?.trim()?.lowercase()) {
                    "c" -> if (coches.isNotEmpty()) ecrire(p, coches)
                    "t" -> ecrire(p, p.changements)
                    "i" -> retouches.classer(p.fichier)
                    "q", null -> break
                }
            }
            if (tout) propositions.enAttente().size.let { if (it > 0) echo("$it morceaux restent en attente. Fausses extensions : sillon reparer") }
            else if (sures) propositions.enAttente().size.let { if (it > 0) echo("$it morceaux attendent encore ton avis : sillon appliquer") }
            echo("$faites morceaux modifiés." + if (faites > 0) " Pour revenir en arrière : sillon annuler" else "")
        }
    }
}

/** Passe en revue des changements de fichiers, un par un ou tous. */
private fun Commande.passer(tout: Boolean, travail: (retouches: Retouches, proposer: (String, () -> Unit) -> Boolean) -> Unit) {
    val dossier = espace.bibliotheque ?: throw PrintMessage("Choisis d'abord ton dossier de musique : sillon bibliotheque <dossier>", 1, true)
    avecVerrou(espace.donnees) {
        var faits = 0
        val retouches = espace.retouches(Bibliotheque(dossier), Ffmpeg(), espace.propositions())
        travail(retouches) { question, action ->
            val choix = if (tout) "o" else terminal.prompt("$question\n  o = oui, q = arrêter, Entrée = non", default = "", showDefault = false)?.trim()?.lowercase()
            if (choix == "o") try { action(); faits++; if (tout) echo("✓ $question") } catch (e: RetoucheRefusee) { echo("✗ ${e.message}") } catch (e: IOException) { echo("✗ ${e.message}") }
            choix != "q" && choix != null
        }
        echo("$faits fichiers changés." + if (faits > 0) " Pour revenir en arrière : sillon annuler" else "")
    }
}

private class Reparer : Commande("reparer", "Donne leur vraie extension aux faux .mp3 et aux .webm, sans réencoder. Repérés par « sillon scanner ».") {
    val tout by option("--tout", help = "Tous, sans question").flag()
    val sansImage by option("--sans-image", help = "Accepter de perdre la vidéo contenue dans certains fichiers").flag()
    override fun executer() = passer(tout) { retouches, proposer ->
        espace.propositions().connus().filter { it.cible != null }.all { p ->
            proposer("${chemin(p.fichier)} → .${p.cible}") { retouches.reparer(p.fichier, sansImage) }
        }
    }
}

private class Ranger : Commande("ranger", "Renomme et déplace les morceaux existants : Artiste/Album/01 Titre. Séparé des métadonnées.") {
    val tout by option("--tout", help = "Tous, sans question").flag()
    override fun executer() = passer(tout) { retouches, proposer ->
        Bibliotheque(espace.bibliotheque!!).morceaux(espace.exclusions).all { f ->
            val place = retouches.placeIdeale(f)
            place == null || proposer("${chemin(f)}\n  → ${chemin(place)}") { retouches.deplacer(f, place) }
        }
    }
}

private class Doublons : Commande("doublons", "Montre les morceaux présents plusieurs fois, d'après le dernier scan. N'efface rien.") {
    override fun executer() {
        val groupes = espace.propositions().doublons().filterNot(espace.doublonsIgnores::contains)
        if (groupes.isEmpty()) echo("Aucun doublon connu.")
        groupes.forEach { g -> echo(g.joinToString("\n") { "${it.duree / 60}:${"%02d".format(it.duree % 60)}  ${it.taille / 1024} Ko  ${chemin(it.fichier)}" } + "\n") }
    }
}

private class Annuler : Commande("annuler", "Rend un morceau exactement comme avant une modification. Sans identifiant : liste les modifications.") {
    val id by argument(help = "Identifiant donné par « sillon annuler »").optional()
    val tout by option("--tout", help = "Annuler toutes les modifications des 90 derniers jours").flag()
    override fun executer() {
        val dossier = espace.bibliotheque ?: arreter("Aucune bibliothèque choisie.")
        avecVerrou(espace.donnees) {
            val retouches = espace.retouches(Bibliotheque(dossier), Ffmpeg(), espace.propositions())
            val liste = retouches.annulables()
            if (id == null && !tout) {
                if (liste.isEmpty()) echo("Aucune modification à annuler.")
                liste.forEach { r -> echo("${JOUR.format(r.date)}  ${r.id}  ${chemin(r.fichier)} : ${r.champs.joinToString { it.nom.lowercase() }.ifEmpty { if (r.suppression) "supprimé" else "devenu ${chemin(r.vers)}" }}") }
            } else {
                val choisies = if (tout) liste else liste.filter { it.id == id }.ifEmpty { arreter("Aucune modification $id.") }
                // De la plus récente à la plus ancienne : un morceau retouché deux fois revient à son origine.
                choisies.forEach { r ->
                    try { retouches.annuler(r); echo("✓ ${chemin(r.fichier)}") } catch (e: RetoucheRefusee) { echo("✗ ${e.message}") }
                }
            }
        }
    }
}

private class Conseils : Commande("conseils", "Suggère des morceaux absents : tes likes YouTube, et la suite des albums entamés. Ne change rien sur YouTube.") {
    val telecharger by option("--telecharger", metavar = "n°", help = "Numéro donné par « sillon conseils ». Un album vaut ses morceaux manquants. Répétable").multiple()
    val ignorer by option("--ignorer", metavar = "n°", help = "Ne plus proposer").multiple()
    val plusTard by option("--plus-tard", metavar = "n°", help = "Mettre de côté").multiple()
    val reproposer by option("--reproposer", metavar = "n°", help = "Annuler « ignorer » ou « plus tard »").multiple()

    /** Court, et le même d'une fois sur l'autre. */
    private fun numero(c: Conseil) = "%08x".format(c.cle.hashCode())

    override fun executer() {
        if (espace.bibliotheque == null) arreter("Choisis d'abord ton dossier de musique : sillon bibliotheque <dossier>")
        val outils = object : Outils { override val telechargeur = YtDlp(); override val audio = Ffmpeg() }
        val conseiller = Conseiller(espace, outils, Catalogue(espace, outils))
        conseiller.chercher()
        val s = conseiller.suivi.value
        s.erreurAimees?.let { echo("Likes : $it.", err = true) }
        s.erreurAlbums?.let { echo("Albums : $it.", err = true) }
        val tous = (s.aimees.orEmpty() + s.albums.orEmpty().flatMap { a -> listOf(a.conseil) + a.manquantes } + s.decisions.values.map { it.conseil }).associateBy(::numero)
        fun lire(numeros: List<String>) = numeros.map { tous[it] ?: arreter("Aucun conseil n'a le numéro $it.") }
        val choix = listOf(Choix.IGNORE to lire(ignorer), Choix.PLUS_TARD to lire(plusTard), null to lire(reproposer))
        val voulus = lire(telecharger)
        choix.forEach { (reponse, liste) -> liste.forEach { conseiller.decider(it, reponse) } }
        if (voulus.isEmpty()) return if (choix.all { it.second.isEmpty() }) montrer(s) else echo("C'est noté.")

        conseiller.demander(voulus)
        val demandes = tous.values.filter { it.cle in conseiller.suivi.value.enCours }.associateBy { it.cle }
        if (demandes.isEmpty()) return echo("Rien à télécharger.")
        conseiller.telecharger()
        val fin = conseiller.suivi.value
        demandes.forEach { (cle, c) -> echo(fin.acquis[cle]?.let { "✓ ${c.artiste} - ${c.titre} → ${chemin(it)}" } ?: "✗ ${c.artiste} - ${c.titre} : ${fin.echecs[cle] ?: "interrompu"}") }
        fin.avis.forEach { echo("Note : $it.") }
        if (fin.echecs.isNotEmpty()) throw ProgramResult(2)
    }

    private fun montrer(s: SuiviConseils) {
        fun ligne(c: Conseil, marge: String = "") = echo("$marge${numero(c)}  ${c.artiste} - ${c.titre}")
        fun titre(nom: String, n: Int) { if (n > 0) echo("\n$nom ($n)") }
        titre("Likés", s.aimeesProposees.size); s.aimeesProposees.forEach { ligne(it) }
        titre("Albums à compléter", s.albumsProposes.size)
        s.albumsProposes.trier(TriDAlbums.COMPLETS).forEach { a -> ligne(a.conseil); a.manquantes.forEach { ligne(it, "    ") } }
        s.ranges(Choix.PLUS_TARD).let { l -> titre("Plus tard", l.size); l.forEach { ligne(it) } }
        s.ranges(Choix.IGNORE).let { l -> titre("Ignorés", l.size); l.forEach { ligne(it) } }
    }
}

private val JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault())

private class Maj : Commande("maj", "Met Sillon à jour depuis GitHub, sans toucher à la configuration du système.") {
    val revenir by option("--revenir", help = "Reprendre la version installée par le système").flag()
    override fun executer() {
        val source = VersionsNix.duPaquet(espace.donnees) ?: arreter("Seul le paquet Nix se met à jour.")
        if (revenir) return echo(if (source.revenir()) "La version du système servira au prochain lancement." else "C'est déjà la version du système.")
        val m = MisesAJour(source)
        m.chercher(seule = false)
        val s = m.suivi.value
        s.erreur?.let { arreter("$it.") }
        echo(if (s.nouvelle == null) "Sillon ${m.actuelle} est à jour." else "Sillon ${s.nouvelle} servira au prochain lancement.")
    }
}

private class Interface : CliktCommand("interface") {
    override fun help(context: Context) = "Ouvre la fenêtre."
    override fun run() {
        ouvrirFenetre(espace)
    }
}

fun main(args: Array<String>) = Sillon().subcommands(Connexion(), RelierAcoustId(), Playlists(), Activer(), Desactiver(), ChoisirBibliotheque(), Recolter(), AfficherHistorique(), Restaurer(), Exclure(), Scanner(), AfficherPropositions(), Appliquer(), Reparer(), Ranger(), Doublons(), Annuler(), Conseils(), AfficherEtat(), Maj(), Interface()).main(args)
