package sillon

import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.*

/**
 * Empreinte sonore au format d'AcoustID : portage de Chromaprint 1.6.2 (algorithme 2, celui de `fpcalc`),
 * © 2010-2016 Lukas Lalinsky, licence MIT. En Kotlin, elle marche aussi sur Android, où `fpcalc` n'existe pas.
 *
 * Attend du son mono à [FREQUENCE] Hz, donné au fil de l'eau. Seules les deux premières minutes comptent.
 */
internal class Chromaprint {
    private val trame = ShortArray(TRAME)
    private var remplie = 0
    private var restants = FREQUENCE * 120
    private val reel = DoubleArray(TRAME)
    private val imaginaire = DoubleArray(TRAME)
    private val recentes = ArrayDeque<DoubleArray>()
    /** Image intégrale des notes : une ligne par pas de temps, une colonne par demi-ton, bordée de zéros. */
    private val image = arrayListOf(DoubleArray(NOTES + 1))

    fun ajouter(son: Short) {
        if (restants == 0) return
        restants--
        trame[remplie++] = son
        if (remplie == TRAME) {
            analyser()
            trame.copyInto(trame, 0, PAS, TRAME)
            remplie = TRAME - PAS
        }
    }

    /** Null si le morceau est trop court. */
    fun empreinte(): String? {
        val codes = (0..image.size - 1 - LARGEUR).map(::code)
        return if (codes.isEmpty()) null else compresser(codes)
    }

    private fun analyser() {
        for (i in 0 until TRAME) { reel[i] = trame[i] * FENETRE[i]; imaginaire[i] = 0.0 }
        fourier(reel, imaginaire)
        val notes = DoubleArray(NOTES)
        for (i in PREMIERE until DERNIERE) notes[NOTE[i]] += reel[i] * reel[i] + imaginaire[i] * imaginaire[i]
        recentes += notes
        if (recentes.size < LISSAGE.size) return
        val lissees = DoubleArray(NOTES) { n -> LISSAGE.indices.sumOf { recentes[it][n] * LISSAGE[it] } }
        recentes.removeFirst()
        val norme = sqrt(lissees.sumOf { it * it })
        val ligne = DoubleArray(NOTES + 1)
        for (n in 0 until NOTES) ligne[n + 1] = ligne[n] + if (norme < 0.01) 0.0 else lissees[n] / norme
        for (n in ligne.indices) ligne[n] += image.last()[n]
        image += ligne
    }

    private fun code(x: Int) = FILTRES.fold(0) { bits, f ->
        val valeur = f.appliquer(x)
        bits shl 2 or when { valeur < f.s0 -> 0; valeur < f.s1 -> 1; valeur < f.s2 -> 3; else -> 2 }
    }

    private fun Filtre.appliquer(x: Int): Double {
        fun aire(x1: Int, y1: Int, x2: Int, y2: Int) = image[x + x2][y + y2] - image[x + x1][y + y2] - image[x + x2][y + y1] + image[x + x1][y + y1]
        val (l, h) = largeur to hauteur
        val (a, b) = when (type) {
            0 -> aire(0, 0, l, h) to 0.0
            1 -> aire(0, h / 2, l, h) to aire(0, 0, l, h / 2)
            2 -> aire(l / 2, 0, l, h) to aire(0, 0, l / 2, h)
            3 -> aire(0, h / 2, l / 2, h) + aire(l / 2, 0, l, h / 2) to aire(0, 0, l / 2, h / 2) + aire(l / 2, h / 2, l, h)
            4 -> aire(0, h / 3, l, 2 * (h / 3)) to aire(0, 0, l, h / 3) + aire(0, 2 * (h / 3), l, h)
            else -> aire(l / 3, 0, 2 * (l / 3), h) to aire(0, 0, l / 3, h) + aire(2 * (l / 3), 0, l, h)
        }
        return ln((1 + a) / (1 + b))
    }

    /** Écarts entre codes voisins, sur 3 bits, avec un complément sur 5 bits pour les grands. */
    private fun compresser(codes: List<Int>): String {
        val normaux = ArrayList<Int>()
        val grands = ArrayList<Int>()
        var precedent = 0
        for (c in codes) {
            var x = c xor precedent
            precedent = c
            var bit = 1
            var dernier = 0
            while (x != 0) {
                if (x and 1 != 0) {
                    val ecart = bit - dernier
                    normaux += minOf(ecart, 7)
                    if (ecart >= 7) grands += ecart - 7
                    dernier = bit
                }
                x = x ushr 1
                bit++
            }
            normaux += 0
        }
        val sortie = ByteArrayOutputStream()
        listOf(1, codes.size shr 16, codes.size shr 8, codes.size).forEach(sortie::write)
        fun tasser(valeurs: List<Int>, bits: Int) {
            var tampon = 0
            var pris = 0
            for (v in valeurs) {
                tampon = tampon or (v shl pris)
                pris += bits
                while (pris >= 8) { sortie.write(tampon); tampon = tampon ushr 8; pris -= 8 }
            }
            if (pris > 0) sortie.write(tampon)
        }
        tasser(normaux, 3)
        tasser(grands, 5)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sortie.toByteArray())
    }

    private class Filtre(val type: Int, val y: Int, val hauteur: Int, val largeur: Int, val s0: Double, val s1: Double, val s2: Double)

    companion object {
        const val FREQUENCE = 11_025
        private const val TRAME = 4096
        private const val PAS = TRAME / 3
        private const val NOTES = 12
        private const val LARGEUR = 16
        private val LISSAGE = doubleArrayOf(0.25, 0.75, 1.0, 0.75, 0.25)
        private val FENETRE = DoubleArray(TRAME) { (0.54 - 0.46 * cos(it * 2 * PI / (TRAME - 1))) / Short.MAX_VALUE }
        private val PREMIERE = (TRAME * 28.0 / FREQUENCE).roundToInt()
        private val DERNIERE = (TRAME * 3520.0 / FREQUENCE).roundToInt()
        private val NOTE = IntArray(DERNIERE) {
            if (it == 0) 0 else { val octave = log2(it.toDouble() * FREQUENCE / TRAME / 27.5); (NOTES * (octave - floor(octave))).toInt() }
        }
        private val COS = DoubleArray(TRAME / 2) { cos(2 * PI * it / TRAME) }
        private val SIN = DoubleArray(TRAME / 2) { -sin(2 * PI * it / TRAME) }

        private val FILTRES = listOf(
            Filtre(0, 4, 3, 15, 1.98215, 2.35817, 2.63523),
            Filtre(4, 4, 6, 15, -1.03809, -0.651211, -0.282167),
            Filtre(1, 0, 4, 16, -0.298702, 0.119262, 0.558497),
            Filtre(3, 8, 2, 12, -0.105439, 0.0153946, 0.135898),
            Filtre(3, 4, 4, 8, -0.142891, 0.0258736, 0.200632),
            Filtre(4, 0, 3, 5, -0.826319, -0.590612, -0.368214),
            Filtre(1, 2, 2, 9, -0.557409, -0.233035, 0.0534525),
            Filtre(2, 7, 3, 4, -0.0646826, 0.00620476, 0.0784847),
            Filtre(2, 6, 2, 16, -0.192387, -0.029699, 0.215855),
            Filtre(2, 1, 3, 2, -0.0397818, -0.00568076, 0.0292026),
            Filtre(5, 10, 1, 15, -0.53823, -0.369934, -0.190235),
            Filtre(3, 6, 2, 10, -0.124877, 0.0296483, 0.139239),
            Filtre(2, 1, 1, 14, -0.101475, 0.0225617, 0.231971),
            Filtre(3, 5, 6, 4, -0.0799915, -0.00729616, 0.063262),
            Filtre(1, 9, 2, 12, -0.272556, 0.019424, 0.302559),
            Filtre(3, 4, 2, 14, -0.164292, -0.0321188, 0.0846339),
        )

        /** Transformée de Fourier rapide, sur place. */
        private fun fourier(re: DoubleArray, im: DoubleArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) { re[i] = re[j].also { re[j] = re[i] }; im[i] = im[j].also { im[j] = im[i] } }
            }
            var taille = 2
            while (taille <= n) {
                val moitie = taille / 2
                val saut = n / taille
                for (debut in 0 until n step taille) for (k in 0 until moitie) {
                    val a = debut + k
                    val b = a + moitie
                    val r = re[b] * COS[k * saut] - im[b] * SIN[k * saut]
                    val i = re[b] * SIN[k * saut] + im[b] * COS[k * saut]
                    re[b] = re[a] - r; im[b] = im[a] - i
                    re[a] += r; im[a] += i
                }
                taille *= 2
            }
        }
    }
}
