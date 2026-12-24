package sillon.bureau

import androidx.compose.ui.window.singleWindowApplication
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.restrictTo
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.mordant.terminal.YesNoPrompt
import sillon.*
import sillon.ui.App
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun dossierConfig() = File(
    System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "${System.getProperty("user.home")}/.config",
    "sillon",
)

private fun dossierDonnees() = File(
    System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "${System.getProperty("user.home")}/.local/share",
    "sillon",
)

private fun fichierBibliotheque() = File(dossierConfig(), "bibliotheque")

private fun sources() = PlaylistsSources(File(dossierConfig(), "sources.tsv"))

private fun connexion() = ConnexionGoogle(
    ClientGoogle.lire(File(dossierConfig(), "client_secret.json")),
    File(dossierConfig(), "jeton"),
)

private fun clesAcoustId() = ClesAcoustId(File(dossierConfig(), "acoustid_key"), File(dossierConfig(), "acoustid_utilisateur"))

private fun ouvrir(url: String) {
    runCatching { ProcessBuilder("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }
        .getOrNull()
}

private fun youtube() = connexion().let { ApiYoutube(jeton = it::jeton) }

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
    override fun help(context: Context) = "Récolte des playlists YouTube et complète les métadonnées d'une bibliothèque musicale."
    override fun run() = Unit
}

private class AfficherEtat : Commande("etat", "Affiche les playlists sources activées.") {
    override fun executer() = echo(resumer(sources().toutes()))
}

private class Connexion : Commande("connexion", "Connecte un compte Google par le navigateur.") {
    override fun executer() {
        connexion().connecter { url ->
            echo("Ouvre cette page si le navigateur ne s'ouvre pas :\n$url")
            ouvrir(url)
        }
        echo("Compte Google connecté.")
    }
}

private class RelierAcoustId : Commande("acoustid", "Autorise la reconnaissance des morceaux au son (compte AcoustID gratuit).") {
    override fun executer() {
        val approuve = clesAcoustId().relier(appareil = "Sillon") { url, code ->
            echo("Approuve la demande sur cette page, code $code :\n$url")
            ouvrir(url)
        }
        echo(if (approuve) "AcoustID est relié." else arreter("La demande n'a pas été approuvée."))
    }
}

private class Playlists : Commande("playlists", "Liste tes playlists YouTube ; [x] marque les playlists sources.") {
    override fun executer() {
        val actives = sources().toutes().map { it.id }.toSet()
        val playlists = youtube().miennes()
        if (playlists.isEmpty()) echo("Ce compte n'a aucune playlist.")
        playlists.forEach { echo("[${if (it.id in actives) "x" else " "}] ${it.id}  ${it.titre} (${it.taille})") }
    }
}

private class Activer : Commande("activer", "Désigne une playlist source, qui sera vidée au fil des récoltes.") {
    val id by argument(help = "Identifiant donné par « sillon playlists »")
    val oui by option("--oui", help = "Ne pas demander de confirmation").flag()
    override fun executer() {
        val playlist = youtube().miennes().find { it.id == id } ?: arreter("Aucune de tes playlists n'a l'identifiant $id.")
        val question = "Chaque récolte retirera de « ${playlist.titre} » (${playlist.taille} vidéos) les morceaux acquis. Activer ?"
        if (!oui && YesNoPrompt(question, terminal, default = false).ask() != true) arreter("Rien n'a été changé.")
        sources().activer(PlaylistSource(playlist.id, playlist.titre))
        echo("« ${playlist.titre} » est une playlist source.")
    }
}

private class Desactiver : Commande("desactiver", "Retire une playlist des playlists sources, sans toucher à son contenu.") {
    val id by argument(help = "Identifiant donné par « sillon playlists »")
    override fun executer() {
        if (sources().toutes().none { it.id == id }) arreter("$id n'est pas une playlist source.")
        sources().desactiver(id)
        echo("Playlist désactivée.")
    }
}

private class ChoisirBibliotheque : Commande("bibliotheque", "Affiche ou choisit le dossier de musique.") {
    val dossier by argument(help = "Dossier existant").optional()
    override fun executer() {
        val fichier = fichierBibliotheque()
        dossier?.let {
            val choisi = File(it).absoluteFile.normalize()
            if (!choisi.isDirectory || !choisi.canWrite()) arreter("$choisi n'est pas un dossier où écrire.")
            fichier.parentFile.mkdirs()
            fichier.writeText(choisi.path)
        }
        echo(if (fichier.exists()) fichier.readText() else "Aucune bibliothèque choisie.")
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
        val dossier = fichierBibliotheque().takeIf { it.exists() }?.let { File(it.readText()) }
            ?: arreter("Choisis d'abord ton dossier de musique : sillon bibliotheque <dossier>")
        if (!dossier.isDirectory) arreter("La bibliothèque $dossier est introuvable.")
        val actives = sources().toutes()
        if (actives.isEmpty()) arreter("Aucune playlist source. Vois « sillon playlists », puis « sillon activer ».")
        val metadonnees = Metadonnees(File(dossierDonnees(), "cache"), clesAcoustId(), Fpcalc())
        val bilan = Recolte(
            youtube(), YtDlp(), Ffmpeg(), Bibliotheque(dossier), dossierDonnees(), Options(mp3, paralleles, reessayer, retirer = !sansRetrait, lrc = lrc), metadonnees,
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

    private fun demander(q: Question): Boolean = oui || YesNoPrompt(
        when (q) {
            is Question.TropLongue -> "« ${q.video.titre} » dure ${q.video.duree / 60} minutes. Télécharger ?"
            is Question.Ressemble -> "« ${q.video.titre} » ressemble à ${q.existant.name}, déjà dans la bibliothèque. Télécharger quand même ?"
        },
        terminal, default = false,
    ).ask() == true
}

private class AfficherHistorique : Commande("historique", "Liste les entrées retirées des playlists sources.") {
    override fun executer() {
        val retraits = historique(dossierDonnees()).tous()
        if (retraits.isEmpty()) echo("Rien n'a encore été retiré.")
        val format = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault())
        retraits.forEach {
            val etat = when (it.etat) { EtatRetrait.PREVU -> "en attente"; EtatRetrait.FAIT -> "retiré"; EtatRetrait.REMIS -> "remis" }
            echo("${format.format(it.date)}  ${etat.padEnd(10)}  ${it.video}  ${it.titre} (${it.playlist.titre})")
        }
    }
}

private class Restaurer : Commande("restaurer", "Remet une vidéo à la fin de sa playlist. Les récoltes suivantes l'y laisseront.") {
    val video by argument(help = "Identifiant donné par « sillon historique »")
    override fun executer() {
        val remis = avecVerrou(dossierDonnees()) { historique(dossierDonnees()).remettre(video, youtube()) }
        if (remis.isEmpty()) arreter("Aucun retrait à annuler pour $video.")
        remis.distinctBy { it.playlist.id }.forEach { echo("« ${it.titre} » est de retour dans « ${it.playlist.titre} ».") }
    }
}

private class Interface : CliktCommand("interface") {
    override fun help(context: Context) = "Ouvre la fenêtre."
    override fun run() {
        val liste = sources().toutes()
        singleWindowApplication(title = "Sillon") { App(liste) }
    }
}

fun main(args: Array<String>) = Sillon().subcommands(Connexion(), RelierAcoustId(), Playlists(), Activer(), Desactiver(), ChoisirBibliotheque(), Recolter(), AfficherHistorique(), Restaurer(), AfficherEtat(), Interface()).main(args)
