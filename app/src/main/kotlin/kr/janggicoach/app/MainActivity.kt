package kr.janggicoach.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) intent.getStringExtra("api")?.let { vm.apiBaseUrl = it }
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val state by vm.state.collectAsStateWithLifecycle()
                    BackHandler(enabled = state.screen != Screen.SETUP) { vm.back() }
                    when (state.screen) {
                        Screen.SETUP -> SetupScreen(state, vm)
                        Screen.GAME -> GameScreen(state, vm)
                        Screen.SETTINGS -> SettingsScreen(state, vm)
                        Screen.LICENSE -> LicenseScreen(vm)
                    }
                }
            }
        }
    }
}

// 판과 말이 돋보이도록 나머지 화면은 무채색에 가깝게 둔다.
private val Light = lightColorScheme(
    primary = Color(0xFF35302A), onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E4DA), onPrimaryContainer = Color(0xFF2A2621),
    secondaryContainer = Color(0xFFEBE6DC), onSecondaryContainer = Color(0xFF35302A),
    background = Color(0xFFF8F7F4), onBackground = Color(0xFF24211D),
    surface = Color(0xFFF8F7F4), onSurface = Color(0xFF24211D),
    surfaceVariant = Color(0xFFECE9E3), onSurfaceVariant = Color(0xFF6B655C),
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE6E2DA),
    outline = Color(0xFFBDB6AA), outlineVariant = Color(0xFFE3DFD7),
    error = Color(0xFFC62828),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFEDE7DB), onPrimary = Color(0xFF2A2621),
    primaryContainer = Color(0xFF3A3630), onPrimaryContainer = Color(0xFFEDE7DB),
    secondaryContainer = Color(0xFF35312B), onSecondaryContainer = Color(0xFFEDE7DB),
    background = Color(0xFF171614), onBackground = Color(0xFFEAE6DE),
    surface = Color(0xFF171614), onSurface = Color(0xFFEAE6DE),
    surfaceVariant = Color(0xFF2C2A26), onSurfaceVariant = Color(0xFFB3ACA0),
    surfaceContainer = Color(0xFF22201D), surfaceContainerHigh = Color(0xFF2A2824), surfaceContainerHighest = Color(0xFF35322D),
    outline = Color(0xFF6E685E), outlineVariant = Color(0xFF3A3731),
    error = Color(0xFFFFB4AB),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
