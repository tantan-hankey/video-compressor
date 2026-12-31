package local.videocompressor.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light) { MainScreen(model) }
        }
    }

    private companion object {
        val Light = lightColorScheme(
            primary = Color(0xFF0F766E),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFCCEFEA),
            onPrimaryContainer = Color(0xFF06302C),
        )
        val Dark = darkColorScheme(
            primary = Color(0xFF6FD6CA),
            onPrimary = Color(0xFF06302C),
            primaryContainer = Color(0xFF134E48),
            onPrimaryContainer = Color(0xFFCCEFEA),
        )
    }
}
