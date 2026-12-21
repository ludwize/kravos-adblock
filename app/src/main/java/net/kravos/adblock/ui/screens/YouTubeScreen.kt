package net.kravos.adblock.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Stage 1 placeholder; the ad-free YouTube client lands in stage 2. */
@Composable
fun YouTubeScreen(registerBack: ((() -> Boolean)?) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("YouTube", style = MaterialTheme.typography.titleLarge)
        Text("Uskoro: YouTube klijent bez reklama.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
