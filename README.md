# 장기 코치

장기를 한 수씩 배우는 안드로이드 앱. 수는 엔진이 계산하고, 이유는 분석 코드가 판에서 뽑아내고, LLM은 그 사실을 풀어 설명하기만 한다. Gemini 키를 넣으면 코치와 말로 묻고 답하며 둘 수 있다("왜 그렇게 둬?", "그다음 수는?", "왼쪽 마를 올려줘", "무를래"). 상대는 18급부터 9단까지 고를 수 있고, 상대가 다음에 둘 것으로 보이는 수를 화살표로 보여 준다. 설정에서 "말로 두기"를 켜면 마이크로 두는 화면도 쓸 수 있다.

<img src="docs/board.png" width="320" alt="장기 코치의 추천 화면">

## 설치

[최신 배포판](https://github.com/Jayden1579/janggi-coach/releases/latest)에서 `janggi-coach-….apk`를 받아 설치한다. 안드로이드 8.0 이상 64비트 기기가 필요하다.
1.1부터는 앱의 **설정 → 앱 업데이트**에서 새 버전을 확인하고 바로 설치할 수 있다.

## 구조

| 계층 | 구현 | 위치 |
| --- | --- | --- |
| 엔진 | Fairy-Stockfish 14.0.1 XQ + 장기 NNUE (휴대폰 안에서 실행) | `engine/`, `core/Engine.kt` |
| 전술 분석기 | 규칙, 교환 계산, 위협·지킴·양걸이·포 다리·멱 등 | `core/Board.kt`, `core/Tactics.kt`, `core/Coach.kt` |
| 코치 | Gemini (`gemini-3.5-flash-lite` 기본) + 답 검사기 | `core/Gemini.kt` |
| 대화 | Gemini 함수 호출로 엔진에 묻고, 부탁받은 수를 둔다 | `core/Chat.kt` |
| 두는 말 | "왼쪽 마를 올려줘", "무르기"는 앱이 규칙으로 알아들음(키 없이도 동작) | `core/MoveWords.kt` |
| 음성 | 안드로이드 음성 인식(설정에서 켠다) | `app/Voice.kt` |
| 화면 | Jetpack Compose | `app/` |

- 상대의 급과 단은 읽는 깊이와 차선수를 섞는 정도로 정한다(`Rank`). 앱 안에서 매긴 순서이며 공인 급수와는 다르다. `JANGGI_RANKS="0,5,18"`을 주고 `:core:test --rerun --tests '*RankTest'`를 돌리면 13급과 18급이 18판을 두어 세기를 잰다.
- 엔진은 두 개를 따로 띄운다. 상대용은 급수에 맞춰 약하게, 코칭용은 항상 최대 기력(후보수 3개)으로 돈다.
- `FactGuard`가 LLM의 답에서 사실 JSON에 없는 좌표·기물·진영을 찾으면 다시 시키고, 또 틀리면 기본 해설을 보여 준다.
- 대화에서도 수의 판단은 엔진이 한다. AI는 `look_ahead` 같은 함수로 물어보고, 답에 적은 수와 확률이 그 결과에 없거나 두지 않고 두었다고 말하면 다시 시킨다. 둘 수 있는 수인지는 앱이 규칙으로 확인한다.
- 기물만 말하고 갈 자리를 말하지 않으면 자리마다 승리 확률을 견준다. 가장 나은 자리가 5%p 이상 앞서면 바로 두고, 아니면 어디로 갈지 묻는다.
- 등급은 승리 확률(엔진 점수를 바꾼 추정값)로 매긴다. 최선의 수보다 4·10·20%p 이상 나쁘면 아쉬운 수·실수·악수, 그렇지 않고 지난 내 차례보다 4·10·20%p 이상 올랐으면 좋은 수·기회를 살린 수·결정적인 수, 나머지는 최선의 수 또는 무난한 수다.
- 규칙은 `janggimodern`으로 고정한다. 빅장 없음, 한수쉼 허용, 점수제(한 덤 1.5), 반복수 반칙패.
- 업데이트는 `core/Update.kt`가 GitHub의 최신 배포판을 확인하고, 받은 파일을 SHA-256으로 검사한 뒤 안드로이드 설치 화면을 연다.
- 좌표는 열(1~9)+행(1~9, 0)이다. 초의 중앙 졸은 57, 엔진 좌표로는 e4.

## 빌드

JDK는 Android Studio에 들어 있는 것을 쓴다(PowerShell).

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:assembleRelease
```

APK는 `app/build/outputs/apk/release/app-release.apk`에 생긴다. 디버그 키로 서명하므로 직접 설치용이다.

### 새 버전 배포

1. `app/build.gradle.kts`에서 `versionCode`와 `versionName`을 올린다.
2. 테스트와 `:app:assembleRelease`를 돌린다. 이미 설치된 앱 위에 업데이트하려면 **처음과 같은 서명 키**로 만들어야 한다.
3. APK 이름을 `janggi-coach-<버전>.apk`로 바꾸고 태그 `v<버전>`으로 배포판을 만든다. 배포판 설명은 앱의 업데이트 칸에 그대로 보인다.

```powershell
gh release create v2.2 janggi-coach-2.2.apk --title "장기 코치 2.2" --notes "바뀐 점"
```

엔진을 다시 컴파일하려면 NDK r27c를 설치하고 Git Bash에서 `engine/build_engine.sh`를 실행한다.

## 테스트

`.\gradlew.bat :core:test`. 무작위 대국의 모든 국면에서 합법수를 엔진과 대조한다. 이 테스트에는 [Fairy-Stockfish 배포판](https://github.com/fairy-stockfish/Fairy-Stockfish/releases/tag/fairy_sf_14_0_1_xq)의 윈도우용 엔진(`.dl/win/fairy.exe`)과 신경망(`.dl/nnue/janggi-85de3dae670a.nnue`)이 있어야 하며, 없으면 건너뛴다.
화면 흐름은 `.\gradlew.bat :app:testDebugUnitTest`로 PC에서 확인하고, 캡처를 `.dl/shots/`에 남긴다. 이 테스트에는 위 두 파일이 꼭 필요하다.
환경 변수 `JANGGI_KEY_FILE`에 API 키 파일을 지정하면 실제 Gemini 호출도 시험한다. 돌릴 때마다 사용료가 드니 대화나 해설을 고쳤을 때만 쓴다.

## API 키

APK에는 키가 없다. 앱의 설정에서 한 번 넣으면 Android Keystore로 암호화해 휴대폰에만 저장한다.

## 라이선스

이 앱의 소스는 [GPL-3.0](LICENSE)으로 공개한다.

| 포함한 것 | 출처 | 라이선스 |
| --- | --- | --- |
| 장기 엔진 (`engine/Fairy-Stockfish`, 수정 없음) | [Fairy-Stockfish `fairy_sf_14_0_1_xq`](https://github.com/fairy-stockfish/Fairy-Stockfish/tree/fairy_sf_14_0_1_xq) | GPL-3.0 |
| 장기 신경망 (`janggi-85de3dae670a.nnue`) | 같은 배포판의 첨부 파일 | 배포판을 따름 |
| 말 놓는 소리 "실제 녹음" (앞뒤를 다듬고 크기를 맞춤) | taure의 [Board Game Pieces](https://freesound.org/people/taure/sounds/555190/), [MerciHanrim/janggi](https://github.com/MerciHanrim/janggi)가 자른 파일 | CC0 |
| 말 놓는 소리 "탁" (`tools/make_move_sounds.py`로 옮김) | [pum005/hansu-janggi](https://github.com/pum005/hansu-janggi)의 `knock()` | GPL-3.0 |
| 말 놓는 소리 "딱" (`tools/make_move_sounds.py`로 옮김) | [nakyung123/janggi-frontend](https://github.com/nakyung123/janggi-frontend)의 `strike()` | GPL-3.0 |
| 장기판과 말 그림 (`tools/make_board_art.py`로 오림) | 저장소 주인이 준비한 그림 | 앱과 같음 |
| 장군 알림 글자 (`tools/make_call_font.py`로 추림) | Noto Serif KR | [OFL-1.1](app/src/main/assets/OFL-1.1.txt) |
| 단추 그림 (`ic_*.xml`, 소리 단추 제외) | [Material Icons](https://github.com/google/material-design-icons) | Apache-2.0 |
