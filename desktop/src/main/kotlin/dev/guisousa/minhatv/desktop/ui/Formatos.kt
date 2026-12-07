package dev.guisousa.minhatv.desktop.ui

import java.text.SimpleDateFormat
import java.util.Date

// Ajudantes que sobraram das telas antigas (já apagadas) e que as telas novas e o player ainda usam.

private val hhmm = SimpleDateFormat("HH:mm")

/** Hora do guia de programação (ex.: "21:30"). */
fun hora(ms: Long): String = synchronized(hhmm) { hhmm.format(Date(ms)) }

/** Tempo do player: "1:02:03" ou "4:05". */
fun relogio(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val ss = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
}

/** true enquanto um campo de texto tem o foco (os atalhos de teclado do app ficam quietos). */
@Volatile var campoDeTextoFocado = false
