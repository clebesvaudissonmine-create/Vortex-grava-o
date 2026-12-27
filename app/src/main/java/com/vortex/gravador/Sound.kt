package com.vortex.gravador

import android.content.SharedPreferences

/** Fonte do áudio da gravação. */
object Sound {
    const val AUTO = 0
    const val GAME = 1
    const val MIC = 2
    const val BOTH = 3
    const val MUTE = 4

    val labels = listOf("Auto", "Jogo", "Mic", "Os dois", "Mudo")

    fun mode(prefs: SharedPreferences): Int {
        if (prefs.contains("sound")) return prefs.getInt("sound", AUTO)
        // Escolha feita numa versão anterior. O antigo padrão (só o jogo) passa a ser o automático.
        return when (prefs.getInt("audiomode", 1)) {
            0 -> MUTE
            2 -> MIC
            3 -> BOTH
            else -> AUTO
        }
    }

    fun usesGame(mode: Int) = mode == AUTO || mode == GAME || mode == BOTH
    fun usesMic(mode: Int) = mode == AUTO || mode == MIC || mode == BOTH
}
