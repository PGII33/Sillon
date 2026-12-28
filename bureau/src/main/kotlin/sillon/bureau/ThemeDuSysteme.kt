package sillon.bureau

import java.util.concurrent.TimeUnit

/** Ce que dit le bureau par son portail, commun à GNOME, KDE et niri. Null s'il ne dit rien : Compose ne sait pas le lire sous Linux. */
internal fun themeSombre(): Boolean? = try {
    val p = ProcessBuilder("busctl", "--user", "call", "org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", "org.freedesktop.portal.Settings", "Read", "ss", "org.freedesktop.appearance", "color-scheme")
        .redirectError(ProcessBuilder.Redirect.DISCARD).start()
    if (!p.waitFor(2, TimeUnit.SECONDS)) { p.destroy(); null } else lireTheme(p.inputStream.bufferedReader().readText())
} catch (_: java.io.IOException) { null }

/** « v v u 1 » : 1 pour sombre, 2 pour clair, 0 sans préférence. */
internal fun lireTheme(reponse: String): Boolean? = when (reponse.trim().substringAfterLast("u ", "")) { "1" -> true; "2" -> false; else -> null }
