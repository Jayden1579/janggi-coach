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
import kr.janggicoach.core.Side

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG) intent.getStringExtra("api")?.let { vm.apiBaseUrl = it }
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            AppTheme(if (state.screen == Screen.GAME) state.active.side else state.config.side) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    BackHandler(enabled = state.screen != Screen.SETUP) { vm.back() }
                    when (state.screen) {
                        Screen.SETUP -> SetupScreen(state, vm)
                        Screen.GAME -> GameScreen(state, vm)
                        Screen.SETTINGS -> SettingsScreen(state, vm)
                        Screen.INFO -> InfoScreen(vm)
                        Screen.LICENSE -> LicenseScreen(vm)
                    }
                }
            }
        }
    }

    /** 앱을 벗어나면 듣기를 멈춘다. */
    override fun onStop() {
        vm.quiet()
        super.onStop()
    }
}

// 나무판과 말이 돋보이도록 바탕은 옅은 종이색으로 두고, 강조색은 내 진영의 색(초 파랑, 한 빨강)을 따른다.
private fun light(side: Side) = lightColorScheme(
    primary = if (side == Side.CHO) BoardColors.cho else BoardColors.han, onPrimary = Color.White,
    primaryContainer = if (side == Side.CHO) Color(0xFFE1E9F6) else Color(0xFFFAE4E2), onPrimaryContainer = Color(0xFF1C2027),
    secondaryContainer = Color(0xFFEAE7E0), onSecondaryContainer = Color(0xFF1C2027),
    background = Color(0xFFF6F4EF), onBackground = Color(0xFF1C2027),
    surface = Color(0xFFF6F4EF), onSurface = Color(0xFF1C2027),
    surfaceVariant = Color(0xFFEAE7E0), onSurfaceVariant = Color(0xFF6B665C),
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE4E0D8),
    outline = Color(0xFFB4BAC4), outlineVariant = Color(0xFFE3DFD6),
    error = Color(0xFFC2410C),
)

private fun dark(side: Side) = darkColorScheme(
    primary = if (side == Side.CHO) Color(0xFF8FB4F2) else Color(0xFFFF9A92), onPrimary = Color(0xFF171614),
    primaryContainer = if (side == Side.CHO) Color(0xFF223452) else Color(0xFF4A2523), onPrimaryContainer = Color(0xFFE8EAEE),
    secondaryContainer = Color(0xFF2D2B28), onSecondaryContainer = Color(0xFFE8EAEE),
    background = Color(0xFF171614), onBackground = Color(0xFFE8EAEE),
    surface = Color(0xFF171614), onSurface = Color(0xFFE8EAEE),
    surfaceVariant = Color(0xFF2D2B28), onSurfaceVariant = Color(0xFFB0AA9F),
    surfaceContainer = Color(0xFF211F1D), surfaceContainerHigh = Color(0xFF2A2825), surfaceContainerHighest = Color(0xFF35322E),
    outline = Color(0xFF5C6470), outlineVariant = Color(0xFF383530),
    error = Color(0xFFFFB086),
)

@Composable
fun AppTheme(side: Side = Side.CHO, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark(side) else light(side), content = content)
