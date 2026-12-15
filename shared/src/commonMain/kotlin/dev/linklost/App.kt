package dev.linklost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview

/** Step-1 placeholder. Replaced by the operator console in step 3. */
@Composable
@Preview
fun App() {
    val platformName = remember { getPlatform().name }
    MaterialTheme {
        Column(
            modifier =
                Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .safeContentPadding()
                    .fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Link Lost", style = MaterialTheme.typography.headlineMedium)
            Text("SIMULATION — not connected to any real vehicle", style = MaterialTheme.typography.labelLarge)
            Text("Running on $platformName", style = MaterialTheme.typography.bodySmall)
        }
    }
}
