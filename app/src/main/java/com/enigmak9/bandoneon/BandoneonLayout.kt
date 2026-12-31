package com.enigmak9.bandoneon

import android.graphics.Color

data class BandoneonButton(
    val id: String,
    val index: Int,
    val isLeft: Boolean,
    val channel: Int,
    val x: Float,
    val y: Float,
    val openMidi: Int,
    val closeMidi: Int,
    val finger: Int,
) {
    fun noteFor(closing: Boolean): Int = if (closing) closeMidi else openMidi
}

data class TroiloZone(
    val assetPath: String,
    val rootMidi: Int,
    val fineCents: Double,
    val keyLo: Int,
    val keyHi: Int,
)

object BandoneonLayout {

    private val NOTE_LATIN = arrayOf("Do", "Do#", "Re", "Mib", "Mi", "Fa", "Fa#", "Sol", "Lab", "La", "Sib", "Si")
    private val NOTE_ANGLO = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

    fun midiToName(midi: Int, latin: Boolean = true): String {
        val pc = ((midi % 12) + 12) % 12
        val oct = (midi / 12) - 1
        val names = if (latin) NOTE_LATIN else NOTE_ANGLO
        return "${names[pc]}$oct"
    }

    fun fingerName(finger: Int): String = when (finger) {
        1 -> "Pulgar"
        2 -> "Índice"
        3 -> "Medio"
        4 -> "Anular"
        5 -> "Meñique"
        else -> "Índice"
    }

    fun fingerRingColor(finger: Int): Int = when (finger) {
        2 -> Color.parseColor("#4FC3F7")
        3 -> Color.parseColor("#81C784")
        4 -> Color.parseColor("#FFB74D")
        5 -> Color.parseColor("#E57373")
        else -> Color.parseColor("#C9A56B")
    }

    fun fingerTextColor(finger: Int): Int = when (finger) {
        2 -> Color.parseColor("#0C4A6E")
        3 -> Color.parseColor("#1B5E20")
        4 -> Color.parseColor("#7A4100")
        5 -> Color.parseColor("#7F1D1D")
        else -> Color.parseColor("#3B2314")
    }

    val TROILO_ZONES = listOf(
        TroiloZone("sounds/mi_troilo/2_f2.wav", 41, -14.0, 0, 43),
        TroiloZone("sounds/mi_troilo/1_bb2.wav", 46, -16.0, 44, 47),
        TroiloZone("sounds/mi_troilo/3_c3.wav", 48, -12.0, 48, 51),
        TroiloZone("sounds/mi_troilo/4_g3.wav", 55, -15.0, 52, 58),
        TroiloZone("sounds/mi_troilo/5_d4.wav", 62, -14.0, 59, 65),
        TroiloZone("sounds/mi_troilo/6_a4.wav", 69, -18.0, 66, 72),
        TroiloZone("sounds/mi_troilo/7_e5.wav", 76, -18.0, 73, 79),
        TroiloZone("sounds/mi_troilo/8_b5.wav", 83, -18.0, 80, 86),
        TroiloZone("sounds/mi_troilo/9_f6.wav", 89, -15.0, 87, 127),
    )

    // Relaxed overlap-free Doble A 142 (Rheinische Tonlage) coordinates: 33 Bass + 38 Treble
    private val RAW_BASS = arrayOf(
        floatArrayOf(342.6f, 70.5f, 36f, 41f, 2f), floatArrayOf(326.6f, 118.8f, 39f, 37f, 2f),
        floatArrayOf(305.4f, 165.0f, 54f, 53f, 3f), floatArrayOf(302.1f, 215.4f, 63f, 71f, 3f),
        floatArrayOf(307.2f, 265.4f, 69f, 68f, 4f), floatArrayOf(316.9f, 314.4f, 67f, 66f, 5f),
        floatArrayOf(346.6f, 353.7f, 47f, 52f, 5f), floatArrayOf(368.0f, 398.0f, 38f, 40f, 5f),
        floatArrayOf(279.6f, 86.4f, 42f, 47f, 2f), floatArrayOf(252.0f, 138.1f, 61f, 56f, 2f),
        floatArrayOf(234.2f, 185.5f, 66f, 64f, 3f), floatArrayOf(235.8f, 235.7f, 62f, 61f, 4f),
        floatArrayOf(233.9f, 286.1f, 59f, 57f, 4f), floatArrayOf(251.2f, 333.6f, 56f, 52f, 5f),
        floatArrayOf(270.4f, 380.4f, 52f, 45f, 5f), floatArrayOf(212.0f, 102.7f, 43f, 54f, 2f),
        floatArrayOf(179.3f, 153.1f, 48f, 65f, 3f), floatArrayOf(175.9f, 203.4f, 64f, 62f, 3f),
        floatArrayOf(169.5f, 253.4f, 60f, 59f, 4f), floatArrayOf(175.9f, 303.7f, 57f, 55f, 4f),
        floatArrayOf(188.6f, 357.2f, 50f, 43f, 5f), floatArrayOf(167.8f, 66.0f, 41f, 42f, 2f),
        floatArrayOf(140.3f, 120.5f, 58f, 48f, 2f), floatArrayOf(113.2f, 176.1f, 65f, 49f, 3f),
        floatArrayOf(110.5f, 227.0f, 51f, 60f, 4f), floatArrayOf(113.3f, 277.9f, 55f, 58f, 4f),
        floatArrayOf(121.0f, 331.3f, 45f, 50f, 5f), floatArrayOf(106.2f, 83.0f, 53f, 67f, 2f),
        floatArrayOf(74.2f, 138.1f, 68f, 63f, 2f), floatArrayOf(61.4f, 202.7f, 49f, 51f, 3f),
        floatArrayOf(56.0f, 253.1f, 46f, 46f, 4f), floatArrayOf(66.4f, 306.8f, 44f, 44f, 5f),
        floatArrayOf(134.0f, 384.4f, 40f, 38f, 5f),
    )

    private val RAW_TREBLE = arrayOf(
        floatArrayOf(756.0f, 77.7f, 58f, 58f, 2f), floatArrayOf(782.7f, 118.5f, 63f, 63f, 2f),
        floatArrayOf(809.7f, 159.0f, 77f, 77f, 3f), floatArrayOf(806.8f, 207.0f, 75f, 76f, 3f),
        floatArrayOf(799.0f, 254.2f, 78f, 80f, 4f), floatArrayOf(797.9f, 302.8f, 81f, 83f, 5f),
        floatArrayOf(772.4f, 346.9f, 85f, 88f, 5f), floatArrayOf(752.0f, 398.0f, 79f, 75f, 5f),
        floatArrayOf(816.0f, 66.0f, 57f, 57f, 2f), floatArrayOf(845.9f, 104.2f, 65f, 65f, 2f),
        floatArrayOf(875.7f, 142.3f, 70f, 64f, 2f), floatArrayOf(872.2f, 190.1f, 68f, 69f, 3f),
        floatArrayOf(866.6f, 238.0f, 71f, 73f, 4f), floatArrayOf(861.4f, 286.2f, 74f, 76f, 4f),
        floatArrayOf(838.8f, 330.8f, 80f, 81f, 5f), floatArrayOf(818.4f, 376.5f, 83f, 85f, 5f),
        floatArrayOf(904.7f, 87.1f, 59f, 59f, 2f), floatArrayOf(932.1f, 126.9f, 64f, 66f, 2f),
        floatArrayOf(938.8f, 174.2f, 73f, 78f, 3f), floatArrayOf(929.1f, 221.2f, 66f, 67f, 3f),
        floatArrayOf(929.6f, 269.1f, 69f, 71f, 4f), floatArrayOf(909.1f, 313.2f, 72f, 74f, 5f),
        floatArrayOf(892.4f, 359.2f, 76f, 79f, 5f), floatArrayOf(975.5f, 104.3f, 60f, 62f, 2f),
        floatArrayOf(988.3f, 150.8f, 62f, 61f, 3f), floatArrayOf(990.2f, 198.9f, 67f, 68f, 3f),
        floatArrayOf(984.4f, 247.2f, 82f, 70f, 4f), floatArrayOf(976.4f, 295.3f, 84f, 72f, 4f),
        floatArrayOf(956.3f, 344.2f, 86f, 86f, 5f), floatArrayOf(1032.8f, 123.9f, 61f, 60f, 2f),
        floatArrayOf(1038.2f, 172.4f, 93f, 91f, 3f), floatArrayOf(1037.6f, 221.3f, 90f, 82f, 3f),
        floatArrayOf(1031.3f, 271.8f, 88f, 84f, 4f), floatArrayOf(1017.6f, 324.1f, 87f, 87f, 5f),
        floatArrayOf(1084.0f, 148.0f, 95f, 93f, 2f), floatArrayOf(1084.0f, 197.7f, 92f, 92f, 3f),
        floatArrayOf(1076.8f, 250.5f, 91f, 90f, 4f), floatArrayOf(1070.3f, 301.1f, 89f, 89f, 5f),
    )

    val BASS_BUTTONS: List<BandoneonButton> = RAW_BASS.mapIndexed { i, r ->
        BandoneonButton("L$i", i, true, 0, r[0], r[1], r[2].toInt(), r[3].toInt(), r[4].toInt())
    }

    val TREBLE_BUTTONS: List<BandoneonButton> = RAW_TREBLE.mapIndexed { i, r ->
        BandoneonButton("R$i", i, false, 1, r[0], r[1], r[2].toInt(), r[3].toInt(), r[4].toInt())
    }
}
