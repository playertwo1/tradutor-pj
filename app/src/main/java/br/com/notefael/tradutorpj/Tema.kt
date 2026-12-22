package br.com.notefael.tradutorpj

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** M58.2 · Cores do app num só lugar, para a tela e o teste de contraste usarem os mesmos valores. */
fun coresDoApp(escuro: Boolean): ColorScheme = if (escuro) {
    darkColorScheme(background = Color(0xff0b1424), surface = Color(0xff131f33), primary = Color(0xff90bcff), onSurface = Color(0xffe8eef8), surfaceVariant = Color(0xff1a2a44), secondaryContainer = Color(0xff254574), onSecondaryContainer = Color(0xffe8eef8), surfaceContainerHighest = Color(0xff1a2a44), onPrimary = Color(0xff0b1424))
} else {
    lightColorScheme(background = Color(0xfff5f8fc), surface = Color.White, primary = Color(0xff0d3b7a), onSurface = Color(0xff0f1f38), surfaceVariant = Color(0xffeaf0fa), secondaryContainer = Color(0xffdce8fb), onSecondaryContainer = Color(0xff0d3b7a), surfaceContainerHighest = Color(0xffeaf0fa))
}

/** Âmbar de rascunho e revisão necessária como texto. */
fun corDeRascunho(escuro: Boolean): Color = if (escuro) Color(0xfffbbf24) else Color(0xff984700)
