package kr.janggicoach.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.janggicoach.core.CoachModel
import kr.janggicoach.core.UpdateClient

private val Pad = 16.dp

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(top = 12.dp), RoundedCornerShape(18.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Toggle(on: Boolean, title: String, onChange: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).toggleable(on, role = Role.Switch) { onChange() }, verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(on, onCheckedChange = null, Modifier.padding(vertical = 6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }) }
    }
}

@Composable
fun SettingsScreen(state: UiState, vm: GameViewModel) {
    val v = state.settings
    var key by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("설정", onBack = { vm.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Pad)) {
            Group("화면") {
                Toggle(v.showWin, "승리 확률", vm::toggleWin)
                Toggle(v.showRival, "상대 예상 수", vm::toggleRival)
                Toggle(v.voiceOn, "말로 두기", vm::toggleVoice)
            }
            Group("소리") {
                Toggle(v.soundOn, "말 놓는 소리", vm::toggleSound)
                if (v.soundOn) Chips(MoveSound.entries, v.sound, { it.label }, vm::setSound)
            }
            Group("AI 코치") {
                OutlinedTextField(
                    value = key, onValueChange = { key = it }, Modifier.fillMaxWidth(),
                    label = { Text(if (v.hasKey) "새 키로 바꾸기" else "Gemini API 키") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.saveKey(key); key = "" }, enabled = key.isNotBlank() && !state.keyChecking) { Text("저장") }
                    if (v.hasKey) {
                        OutlinedButton(onClick = vm::checkKey, enabled = !state.keyChecking) { Text("연결 확인") }
                        TextButton(onClick = vm::deleteKey) { Text("키 지우기") }
                    }
                }
                if (state.keyChecking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                state.keyCheck?.let { Text(it, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.primary) }
                if (v.hasKey) Chips(CoachModel.entries, v.model, { "${it.label} · ${it.id.removePrefix("gemini-")}" }) { vm.setSettings(v.copy(model = it)) }
                Text("대화와 판의 상황은 Google로 보내집니다.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            UpdateGroup(state.update, vm)
            TextButton(onClick = { vm.open(Screen.INFO) }, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 12.dp)) { Text("규칙과 정보") }
        }
    }
}

/** 설정에서 덜어 낸 긴 글 */
@Composable
fun InfoScreen(vm: GameViewModel) = Column(Modifier.fillMaxSize().safeDrawingPadding()) {
    TopBar("규칙과 정보", onBack = { vm.back() })
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Pad)) {
        val style = MaterialTheme.typography.bodyMedium
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Group("규칙") {
            Text(
                "빅장이 없는 현대 규칙을 씁니다. 장군이 아닐 때는 한 수 쉴 수 있고, 서로 쉬면 남은 점수(차 13, 포 7, 마 5, 상 3, 사 3, 졸·병 2, 한은 덤 1.5)로 승부를 가립니다. 같은 수를 계속 되풀이하면 반칙패입니다.\n\n" +
                    "승리 확률은 양쪽이 끝까지 잘 둔다고 보고 엔진이 매긴 점수를 바꾼 추정값입니다.\n\n" +
                    "급과 단은 이 앱에서 매긴 세기의 순서이며 공인 급수와는 다릅니다.\n\n" +
                    "좌표는 세로줄 번호(1~9) 다음에 가로줄 번호(1~9, 0)를 붙여 읽습니다. 초의 중앙 졸은 57입니다.",
                style = style, color = muted,
            )
        }
        Group("만든 재료") {
            Text(
                "앱 소스: ${UpdateClient.REPOSITORY} (GPL-3.0)\n장기 엔진: Fairy-Stockfish 14.0.1 XQ (GPL-3.0)\n장군 글꼴: Noto Serif KR (OFL-1.1)\n단추 그림: Material Icons (Apache-2.0)\n말 놓는 소리: taure의 녹음(CC0)을 MerciHanrim/janggi에서 가져옴, 탁은 pum005/hansu-janggi (GPL-3.0), 딱은 nakyung123/janggi-frontend (GPL-3.0)",
                style = style, color = muted,
            )
            TextButton(onClick = { vm.open(Screen.LICENSE) }, contentPadding = PaddingValues(0.dp)) { Text("오픈소스 라이선스 보기") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun UpdateGroup(u: UpdateState, vm: GameViewModel) {
    Group("앱 업데이트") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (u) {
                    UpdateState.Latest -> "${BuildConfig.VERSION_NAME} · 최신 버전입니다"
                    is UpdateState.Available -> "${BuildConfig.VERSION_NAME} → ${u.release.version}"
                    is UpdateState.Downloading -> "${u.release.version} 받는 중 ${(u.progress * 100).toInt()}%"
                    is UpdateState.Ready -> "${u.release.version} 받기 완료"
                    else -> "현재 버전 ${BuildConfig.VERSION_NAME}"
                },
                Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            )
            when (u) {
                is UpdateState.Available -> Button(onClick = { vm.downloadUpdate(u.release) }) { Text("받아서 설치") }
                is UpdateState.Ready -> Button(onClick = { vm.install(u.apk) }) { Text("설치") }
                is UpdateState.Downloading -> {}
                else -> OutlinedButton(onClick = vm::checkUpdate, enabled = u != UpdateState.Checking) {
                    Text(if (u == UpdateState.Checking) "확인하는 중" else "업데이트 확인")
                }
            }
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        when (u) {
            is UpdateState.Available -> Text(
                listOf(u.release.notes, "크기 %.1fMB".format(u.release.size / 1e6)).filter { it.isNotBlank() }.joinToString("\n\n"),
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            is UpdateState.Downloading -> LinearProgressIndicator(progress = { u.progress }, Modifier.fillMaxWidth().padding(top = 8.dp))
            is UpdateState.Ready -> Text(
                "안드로이드가 물으면 ‘이 출처 허용’을 켜고 설치를 누르세요. 저장한 키와 대국은 그대로 남습니다.",
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            is UpdateState.Failed -> Text(u.message, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error)
            else -> {}
        }
    }
}

@Composable
fun LicenseScreen(vm: GameViewModel) {
    val context = LocalContext.current
    val lines by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            listOf("GPL-3.0.txt", "OFL-1.1.txt").flatMap { f -> context.assets.open(f).bufferedReader().use { it.readLines() } + listOf("", "") }
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("오픈소스 라이선스", onBack = { vm.back() })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = Pad, vertical = 8.dp)) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.Unspecified) }
        }
    }
}
