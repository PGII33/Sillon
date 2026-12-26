package sillon.bureau

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import sillon.EtatLecteur
import sillon.Lecteur
import sillon.Morceau
import java.io.IOException
import java.io.InputStream
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread

private const val FREQUENCE = 48_000
private const val OCTETS_PAR_MS = FREQUENCE * 4 / 1000

/** Où va le son : 48 kHz, stéréo, 16 bits. */
internal interface SortieSon : AutoCloseable {
    /** Attend qu'il y ait de la place. Rend le nombre d'octets pris, moins que [taille] si la sortie est en pause. */
    fun ecrire(octets: ByteArray, debut: Int, taille: Int): Int
    fun pause(oui: Boolean)
    /** Attend que tout soit entendu. */
    fun finir()
}

private class SortieSysteme : SortieSon {
    private val ligne: SourceDataLine = AudioFormat(FREQUENCE.toFloat(), 16, 2, true, false).let { f -> AudioSystem.getSourceDataLine(f).apply { open(f, 200 * OCTETS_PAR_MS); start() } }
    override fun ecrire(octets: ByteArray, debut: Int, taille: Int) = ligne.write(octets, debut, taille)
    override fun pause(oui: Boolean) = if (oui) ligne.stop() else ligne.start()
    override fun finir() = ligne.drain()
    override fun close() { ligne.stop(); ligne.flush(); ligne.close() }
}

/** Son décodé d'un morceau, à partir d'un instant. */
internal class Decodage(val son: InputStream, private val arreter: () -> Unit) : AutoCloseable { override fun close() = arreter() }

/** Une coupure ne doit pas passer pour la fin du morceau. */
private val RESEAU = listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_on_network_error", "1", "-reconnect_on_http_error", "5xx", "-reconnect_delay_max", "4", "-rw_timeout", "15000000")

private fun decoder(morceau: Morceau, depart: Long): Decodage {
    val processus = ProcessBuilder(
        listOf("ffmpeg", "-nostdin", "-v", "quiet") + (if (morceau.adresse != null) RESEAU else emptyList()) +
            listOf("-ss", "${depart}ms", "-i", morceau.adresse ?: morceau.fichier.path, "-map", "0:a:0", "-ac", "2", "-ar", "$FREQUENCE", "-f", "s16le", "pipe:1"),
    ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    return Decodage(processus.inputStream) { processus.destroy() }
}

/** Lecture sur PC : ffmpeg décode, Java joue. Un fil par morceau ; celui qui n'est plus d'actualité s'arrête de lui-même. */
internal class LecteurPc(
    private val ouvrir: () -> SortieSon = ::SortieSysteme, private val decoder: (Morceau, Long) -> Decodage = ::decoder,
) : Lecteur {
    override val etat = MutableStateFlow(EtatLecteur())
    private val verrou = Object()
    private var actuel: Tour? = null

    private inner class Tour(val morceau: Morceau, val depart: Long) {
        var sortie: SortieSon? = null
        var decodage: Decodage? = null
        val valable: Boolean get() = actuel === this

        /** Rend la main quand le morceau est fini, ou null s'il a été remplacé. */
        fun jouer(): Boolean? {
            val d = decoder(morceau, depart)
            val s = try { ouvrir() } catch (e: Exception) { d.close(); throw e }
            synchronized(verrou) { decodage = d; sortie = s; if (!valable) return null.also { fermer() }; if (!etat.value.joue) s.pause(true) }
            val tampon = ByteArray(40 * OCTETS_PAR_MS)
            var joues = 0L
            var vue = -1L
            while (true) {
                val lus = try { d.son.readNBytes(tampon, 0, tampon.size) } catch (e: IOException) { if (valable) throw e else return null }
                if (lus == 0) break
                if (joues == 0L) synchronized(verrou) { if (valable) etat.update { it.copy(charge = false) } }
                var ecrits = 0
                while (ecrits < lus) {
                    synchronized(verrou) { while (valable && !etat.value.joue) verrou.wait(); if (!valable) return null }
                    ecrits += s.ecrire(tampon, ecrits, lus - ecrits)
                }
                joues += lus
                val position = depart + joues / OCTETS_PAR_MS
                if (position / 250 != vue) { vue = position / 250; synchronized(verrou) { if (valable) etat.update { it.copy(position = position) } } }
            }
            // Un saut tout près de la fin peut ne rien donner.
            if (joues == 0L && (depart == 0L || morceau.adresse != null && depart < etat.value.duree - 5_000)) return false
            s.finir()
            return true
        }

        fun fermer() { decodage?.close(); sortie?.close() }
    }

    private fun lancer(index: Int, depart: Long = 0, joue: Boolean = true): Unit = synchronized(verrou) {
        actuel?.fermer()
        val morceau = etat.value.file.getOrNull(index) ?: return
        etat.update { it.copy(index = index, joue = joue, position = depart, duree = morceau.duree * 1000L, charge = morceau.adresse != null) }
        val tour = Tour(morceau, depart)
        actuel = tour
        verrou.notifyAll()
        thread(name = "lecture", isDaemon = true) {
            val erreur = try {
                when (tour.jouer()) { null -> return@thread; true -> null; false -> "Lecture impossible : ${morceau.titre}" }
            } catch (e: IOException) { "Lecture impossible : ${e.message}" }
            catch (_: LineUnavailableException) { SANS_SON } catch (_: IllegalArgumentException) { SANS_SON }
            synchronized(verrou) {
                if (!tour.valable) return@thread
                etat.update { it.copy(erreur = erreur, charge = false) }
                // Sans sortie audio, les suivants échoueraient aussi.
                if (erreur != SANS_SON && index < etat.value.file.lastIndex) lancer(index + 1)
                else { tour.fermer(); actuel = null; etat.update { it.copy(joue = false, position = 0) } }
            }
        }
    }

    override fun jouer(file: List<Morceau>, depart: Int) = synchronized(verrou) { etat.value = EtatLecteur(file); lancer(depart) }

    override fun basculer(): Unit = synchronized(verrou) {
        if (etat.value.courant == null) return
        if (actuel == null) return lancer(etat.value.index)
        val joue = !etat.value.joue
        etat.update { it.copy(joue = joue) }
        actuel?.sortie?.pause(!joue)
        verrou.notifyAll()
    }

    override fun suivant() = synchronized(verrou) { if (etat.value.index < etat.value.file.lastIndex) lancer(etat.value.index + 1) }
    override fun precedent() = synchronized(verrou) { etat.value.let { lancer(if (it.position > Lecteur.DEBUT_MS) it.index else maxOf(0, it.index - 1)) } }
    override fun aller(position: Long) = synchronized(verrou) { etat.value.let { lancer(it.index, position.coerceIn(0, maxOf(0, it.duree - 500)), it.joue) } }
    override fun choisir(index: Int) = lancer(index)
    override fun fermer() = synchronized(verrou) { actuel?.fermer(); actuel = null; verrou.notifyAll(); etat.value = EtatLecteur() }

    private companion object { const val SANS_SON = "Aucune sortie audio disponible" }
}
