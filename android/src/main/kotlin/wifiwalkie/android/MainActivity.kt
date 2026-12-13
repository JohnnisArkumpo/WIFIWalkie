package wifiwalkie.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme

/**
 * The app's only screen. It just hosts [WalkieApp] in a dark theme; the screen's
 * layout is in Screens.kt and everything it shows comes from [WalkieViewModel].
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw under the status and navigation bars; the screen pads itself around them.
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    WalkieApp()
                }
            }
        }
    }
}
