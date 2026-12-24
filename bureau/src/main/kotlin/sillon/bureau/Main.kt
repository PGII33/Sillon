package sillon.bureau

import androidx.compose.ui.window.singleWindowApplication
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.mordant.terminal.YesNoPrompt
import sillon.*
import sillon.ui.App
import java.io.File
import java.io.IOException

private fun dossierConfig() = File(
    System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "${System.getProperty("user.home")}/.config",
    "sillon",
)

private fun sources() = PlaylistsSources(File(dossierConfig(), "sources.tsv"))

private fun connexion() = ConnexionGoogle(
    ClientGoogle.lire(File(dossierConfig(), "client_secret.json")),
    File(dossierConfig(), "jeton"),
)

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
    } catch (e: IOException) {
        arreter("Réseau ou fichier inaccessible : ${e.message ?: e.javaClass.simpleName}")
    }

    protected fun arreter(message: String): Nothing = throw PrintMessage(message, statusCode = 1, printError = true)
}

private class Sillon : CliktCommand("sillon") {
    override fun help(context: Context) = "Récolte des playlists YouTube et complète les métadonnées d'une bibliothèque musicale."
    override fun run() = Unit
}

private class Etat : Commande("etat", "Affiche les playlists sources activées.") {
    override fun executer() = echo(resumer(sources().toutes()))
}

private class Connexion : Commande("connexion", "Connecte un compte Google par le navigateur.") {
    override fun executer() {
        connexion().connecter { url ->
            echo("Ouvre cette page si le navigateur ne s'ouvre pas :\n$url")
            runCatching {
                ProcessBuilder("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            }
        }
        echo("Compte Google connecté.")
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

private class Interface : CliktCommand("interface") {
    override fun help(context: Context) = "Ouvre la fenêtre."
    override fun run() {
        val liste = sources().toutes()
        singleWindowApplication(title = "Sillon") { App(liste) }
    }
}

fun main(args: Array<String>) = Sillon().subcommands(Connexion(), Playlists(), Activer(), Desactiver(), Etat(), Interface()).main(args)
