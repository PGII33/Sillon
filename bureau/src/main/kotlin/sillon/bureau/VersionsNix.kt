package sillon.bureau

import sillon.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Mises à jour sur NixOS, sans mot de passe ni changement de la configuration du système : la version publiée est construite par Nix,
 * et un lien dans [donnees] la désigne. Le lanceur du paquet démarre celle du lien tant qu'elle est plus récente que celle du système.
 * [lanceur] : la commande `sillon` du paquet.
 */
internal class VersionsNix(donnees: File, private val lanceur: String, private val lancer: (List<String>) -> String = ::executer) : SourceDeVersions {
    private val lien = File(donnees, LIEN)
    private val presente: Version? get() = File(lien, "share/sillon/version").takeIf { it.exists() }?.let { Version.lire(it.readText()) }

    /** Le système a rattrapé son retard : Nix pourra effacer l'ancienne version. */
    fun oublier(actuelle: Version) { if (presente?.let { it < actuelle } == true) revenir() }
    /** Retour à la version installée par le système. Rend faux si c'est déjà elle. */
    fun revenir(): Boolean = Files.deleteIfExists(lien.toPath())

    override fun derniere(): Version? = lancer(listOf("git", "ls-remote", "--tags", "--refs", DEPOT, "v*")).lines()
        .mapNotNull { Version.lire(it.substringAfter("refs/tags/", "")) }.maxOrNull()

    override fun preparer(version: Version, avance: (Float) -> Unit) {
        if (presente == version) return
        lien.parentFile.mkdirs()
        lancer(listOf("nix", "--extra-experimental-features", "nix-command flakes", "build", "--no-write-lock-file", "--out-link", lien.path, "git+$DEPOT?ref=refs/tags/v$version&shallow=1#sillon"))
        if (presente != version) throw MiseAJourImpossible("La version construite n'est pas la $version")
    }

    /** Ferme cette fenêtre et ouvre la nouvelle. */
    override fun installer(version: Version) {
        ProcessBuilder(lanceur, "interface").redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        Runtime.getRuntime().exit(0)
    }

    companion object {
        const val LIEN = "version"
        private const val DEPOT = "https://github.com/${VersionsGitHub.DEPOT}"

        /** Null hors du paquet Nix, comme pendant le développement. */
        fun duPaquet(donnees: File): VersionsNix? = System.getenv("SILLON_LANCEUR")?.let { VersionsNix(donnees, it) }

        private fun executer(commande: List<String>): String {
            val erreurs = File.createTempFile("sillon", ".log")
            try {
                val p = ProcessBuilder(commande).redirectError(erreurs).apply {
                    // Personne n'est devant pour répondre à une question.
                    environment()["GIT_TERMINAL_PROMPT"] = "0"
                }.start()
                val arret = Thread { p.destroy() }.also(Runtime.getRuntime()::addShutdownHook)
                try {
                    p.outputStream.close()
                    val sortie = p.inputStream.bufferedReader().readText()
                    p.waitFor()
                    if (p.exitValue() != 0) throw MiseAJourImpossible(raison(commande.first(), erreurs.readText()))
                    return sortie
                } finally {
                    p.destroy(); p.waitFor(5, TimeUnit.SECONDS)
                    runCatching { Runtime.getRuntime().removeShutdownHook(arret) }
                }
            } catch (e: IOException) {
                throw if (e is MiseAJourImpossible) e else MiseAJourImpossible("${commande.first()} ne se lance pas")
            } finally { erreurs.delete() }
        }

        private fun raison(programme: String, erreurs: String) = when {
            "Could not resolve" in erreurs || "timed out" in erreurs || "Network is unreachable" in erreurs -> "GitHub ne répond pas"
            else -> "$programme a échoué : ${erreurs.lines().lastOrNull { it.isNotBlank() }?.trim()?.take(200) ?: "sans explication"}"
        }
    }
}
