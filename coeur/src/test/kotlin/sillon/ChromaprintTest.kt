package sillon

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.*

class ChromaprintTest {
    /** Vingt secondes d'accords changeants. */
    private val sons = ShortArray(Chromaprint.FREQUENCE * 20) { i ->
        val t = i.toDouble() / Chromaprint.FREQUENCE
        val note = 220 * Math.pow(2.0, ((t * 3).toInt() * 7 % 12) / 12.0)
        ((sin(2 * PI * note * t) + 0.6 * sin(2 * PI * note * 1.5 * t) + 0.3 * sin(2 * PI * note * 4 * t)) * 9_000).toInt().toShort()
    }

    private fun empreinte(sons: ShortArray) = Chromaprint().also { sons.forEach(it::ajouter) }.empreinte()

    @Test fun `même empreinte que fpcalc 1_6_2`() {
        assertEquals(ATTENDU, empreinte(sons))
    }

    @Test fun `un son trop court n'a pas d'empreinte`() = assertNull(empreinte(sons.copyOf(Chromaprint.FREQUENCE)))
}

/** Rendue par `fpcalc` pour les mêmes sons. */
private const val ATTENDU =
    "AQAAjIobZVEkBXqyBKxw98IXbE-q4XiSvDgDfTl-vMczwcd-PB_eB0_So6dx50eVI_ke5OECvyFusM6O6EJy8vjxhMcf-MdDE0nO6ERWZcLT9ML9YHsY4SKe" +
    "F1-QPMwRJyTu4tnR_JiOHz_x6OiZ5fjHC1WQ50iuEc3TgrmDH9GVOUby5fgvvDh6onlpRM-L5JrAiT6exjn80NiDH1cuvAlUZcRzPMN9-DieL8Wp3HiMc7Hw" +
    "FGeO5IkyRCKZo7kB9juSPDvyB89xP7jgYx8vSF90_MfdY3oUNFeFS3iSHF8CfcePh8cpwsdz4x8-5cHjo_liPM3RhEiu5MgXwneI_Sn47IiuIzl_fMfT44F_" +
    "7DWR6FlO5AmFxz3GB34Y4cKVF8-O5EuCOAchBEUkKSSkIEwxLSwSRjDBACAUMKEoMgIAEAxxEFAhgABAgcYUgIAxBsRCxjAgAADAOIAUhEYBA5gQEykiBBBK" +
    "M6cgAYYxpBUxBDgHgANGAWQEAcADw5ESQhBhhFGIJIoEFYQpphFCxAAnFJCAEQQAQoYqAIAGBkTggBFAMAUSQ1AQ"
