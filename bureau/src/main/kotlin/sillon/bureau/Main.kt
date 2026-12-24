package sillon.bureau

import androidx.compose.ui.window.singleWindowApplication
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import sillon.PlaylistsSources
import sillon.resumer
import sillon.ui.App
import java.io.File

private fun dossierConfig() = File(
    System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "${System.getProperty("user.home")}/.config",
    "sillon",
)

private fun sources() = PlaylistsSources(File(dossierConfig(), "sources.tsv"))

private class Sillon : CliktCommand("sillon") {
    override fun help(context: Context) = "Récolte des playlists YouTube et complète les métadonnées d'une bibliothèque musicale."
    override fun run() = Unit
}

private class Etat : CliktCommand("etat") {
    override fun help(context: Context) = "Affiche les playlists sources activées."
    override fun run() = echo(resumer(sources().toutes()))
}

private class Interface : CliktCommand("interface") {
    override fun help(context: Context) = "Ouvre la fenêtre."
    override fun run() {
        val liste = sources().toutes()
        singleWindowApplication(title = "Sillon") { App(liste) }
    }
}

fun main(args: Array<String>) = Sillon().subcommands(Etat(), Interface()).main(args)
