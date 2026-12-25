"""앱에 넣을 말 놓는 소리(app/src/main/res/raw/*.wav)를 만든다.

    python tools/make_move_sounds.py [녹음 폴더]

- move_real, take_real: 실제 보드게임 말을 녹음한 소리.
  taure의 "Board Game Pieces"(CC0, https://freesound.org/people/taure/sounds/555190/)를
  MerciHanrim/janggi가 잘라 만든 assets/sound/janggi_sfx_move.mp3, janggi_sfx_capture.mp3에서
  앞의 빈 부분을 없애고 크기를 맞춘다. 녹음 폴더에는 두 파일을 44.1kHz 모노 16비트로 푼
  move.wav, capture.wav가 있어야 한다. 폴더를 주지 않으면 이 두 소리는 건드리지 않는다.
- move_tak, take_tak: pum005/hansu-janggi(GPL-3.0) site/assets/js/game.js의 knock()을 옮긴 것.
- move_ttak, take_ttak: nakyung123/janggi-frontend(GPL-3.0) src/audio/sound.ts의 strike()를 옮긴 것.
"""
import sys
import wave
from pathlib import Path

import numpy as np
from scipy.signal import lfilter

RATE = 44100
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"
rng = np.random.default_rng(1)


def bandpass(x, hz, q):
    """Web Audio의 bandpass 필터와 같은 식"""
    w = 2 * np.pi * hz / RATE
    a = np.sin(w) / (2 * q)
    return lfilter([a, 0, -a], [1 + a, -2 * np.cos(w), 1 - a], x)


def ramp(start, end, seconds, n):
    """exponentialRampToValueAtTime: start에서 end까지 지수로 변한 뒤 머문다."""
    t = np.minimum(np.arange(n) / RATE / seconds, 1)
    return start * (end / start) ** t


def tak(taking):
    vol = 1 if taking else .7
    n = int(.15 * RATE)
    k = int(.05 * RATE)
    noise = np.zeros(n)
    noise[:k] = rng.uniform(-1, 1, k) * (1 - np.arange(k) / k) ** 5
    knock = bandpass(noise, 1500 if taking else 1900, 1.1) * .9 * vol
    pitch = ramp(300 if taking else 380, 140, .09, n)
    body = np.sin(2 * np.pi * np.cumsum(pitch) / RATE) * ramp(.55 * vol, .001, .14, n)
    return knock + body


MOVE = dict(hz=2800, noise=.5, decay=.02, gain=.6, partials=[(210, .16, .15), (640, .26, .1), (1520, .18, .055), (3100, .1, .028)])
CAPTURE = dict(hz=2100, noise=.62, decay=.028, gain=.75, partials=[(165, .24, .2), (520, .3, .13), (1280, .2, .07), (2700, .1, .03)])


def strike(hit):
    n = int(.22 * RATE)
    t = np.arange(n) / RATE
    k = int((hit["decay"] + .02) * RATE)
    noise = np.zeros(n)
    noise[:k] = (bandpass(rng.uniform(-1, 1, n), hit["hz"], 1.1) * ramp(hit["noise"], 1e-4, hit["decay"], n))[:k]
    ring = sum(np.sin(2 * np.pi * hz * t) * ramp(amp, 1e-4, d, n) for hz, amp, d in hit["partials"])
    return (noise + ring) * hit["gain"]


def ttak(taking):
    if not taking:
        return strike(MOVE)
    # 상대 말을 걷어 내고, 잠깐 뒤에 내려놓는다.
    first, second, gap = strike(MOVE) * .5, strike(CAPTURE), int(.055 * RATE)
    out = np.zeros(gap + len(second))
    out[:len(first)] += first
    out[gap:] += second
    return out


def recording(path):
    with wave.open(str(path)) as w:
        assert (w.getframerate(), w.getnchannels(), w.getsampwidth()) == (RATE, 1, 2), path
        s = np.frombuffer(w.readframes(w.getnframes()), "<i2") / 32768
    # 앞의 빈 부분이 남아 있으면 말이 놓이는 순간보다 소리가 늦게 난다.
    onset = int(np.argmax(np.abs(s) > .05 * np.abs(s).max()))
    s = s[max(0, onset - RATE // 1000):].copy()
    fade = int(.012 * RATE)
    s[-fade:] *= np.linspace(1, 0, fade)
    return s


def loudness(s):
    """휴대폰 스피커로 들을 때의 크기. 낮은 음은 스피커가 잘 내지 못하므로 덜 쳐서 가장 큰 50ms를 잰다."""
    n = int(RATE * .05)
    s = np.pad(s, (0, n))
    f = np.fft.rfftfreq(len(s), 1 / RATE)
    s = np.fft.irfft(np.fft.rfft(s) * f ** 2 / (f ** 2 + 500 ** 2), len(s))
    return np.sqrt(np.convolve(s ** 2, np.ones(n) / n, "valid").max())


def main():
    sounds = {"tak": (tak(False), tak(True)), "ttak": (ttak(False), ttak(True))}
    if len(sys.argv) > 1:
        sounds["real"] = tuple(recording(Path(sys.argv[1]) / f) for f in ("move.wav", "capture.wav"))
    for name, pair in sounds.items():
        for kind, s in zip(("move", "take"), pair):
            # 어느 소리를 골라도 비슷한 크기로 들리게 하되 찌그러지지는 않게 한다.
            s = s * min(.08 / loudness(s), .95 / np.abs(s).max())
            s[-64:] *= np.linspace(1, 0, 64)
            with wave.open(str(OUT / f"{kind}_{name}.wav"), "wb") as w:
                w.setnchannels(1)
                w.setsampwidth(2)
                w.setframerate(RATE)
                w.writeframes((s * 32767).astype("<i2").tobytes())
            print(f"{kind}_{name}.wav {len(s) / RATE * 1000:.0f}ms 최대 {np.abs(s).max():.2f} 크기 {loudness(s):.3f}")


main()
