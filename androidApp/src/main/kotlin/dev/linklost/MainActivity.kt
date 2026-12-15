package dev.linklost

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import dev.linklost.designsystem.DensityMode
import dev.linklost.ui.ConsoleUiState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            // Edge-to-edge is enforced on current Android: keep the console clear of system bars and cutouts.
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // Tablets are touch-first and often used with gloves: open in Glove density (56 dp targets, slide-to-commit).
                App(ConsoleUiState(density = DensityMode.Glove))
            }
        }
    }
}
