package top.jianpushibie.wishplanet

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = OfflineStore(applicationContext)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF76519A),
                    onPrimary = Color.White,
                    secondary = Color(0xFF477C76),
                    background = Color(0xFFF7F3FA),
                    surface = Color.White,
                    onSurface = Color(0xFF2D2536),
                    onSurfaceVariant = Color(0xFF766D80)
                )
            ) {
                OfflineWishPlanet(store)
            }
        }
    }
}
