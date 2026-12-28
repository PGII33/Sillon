package sillon.bureau

import sillon.MisesAJour
import sillon.Version
import java.io.File
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class VersionsNixTest {
    private val racine = createTempDirectory().toFile()
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    @Test fun `une étiquette publiée est construite, puis oubliée quand le système la dépasse`() {
        val demandes = ArrayList<List<String>>()
        val source = VersionsNix(racine, "sillon") { c ->
            demandes += c
            if (c[0] == "git") "a\trefs/tags/v0.9.0\nb\trefs/tags/v0.10.0\nc\trefs/tags/v0.11.0-essai\n"
            else "".also {
                val paquet = File(racine, "paquet"); File(paquet, "share/sillon").mkdirs(); File(paquet, "share/sillon/version").writeText("0.10.0\n")
                Files.createSymbolicLink(File(c[c.indexOf("--out-link") + 1]).toPath(), paquet.toPath())
            }
        }
        val m = MisesAJour(source, Version(0, 9, 0)); m.chercher(true)
        assertNull(m.suivi.value.erreur); assertEquals(Version(0, 10, 0), m.suivi.value.nouvelle); assertTrue(m.suivi.value.prete)
        assertTrue(demandes.last().last().contains("ref=refs/tags/v0.10.0"))
        MisesAJour(source, Version(0, 9, 0)).chercher(true); assertEquals(1, demandes.count { it[0] == "nix" }, "déjà construite")
        source.oublier(Version(0, 10, 0)); assertTrue(File(racine, "version").exists())
        source.oublier(Version(0, 11, 0)); assertFalse(File(racine, "version").exists()); assertFalse(source.revenir())
        assertTrue(File(racine, "paquet").exists(), "seul le lien part")
    }
}
