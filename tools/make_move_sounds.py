"""나무 말을 장기판에 놓는 소리를 계산으로 만든다. 녹음이나 다른 앱의 소리는 쓰지 않는다.

부딪히는 순간의 짧은 잡음에, 말(높은 음·짧은 울림)과 판(낮은 음·조금 긴 울림)의 진동을 더한다.
잡을 때는 말끼리 닿는 가벼운 소리가 먼저 나고 바로 놓는 소리가 이어진다. numpy 필요
사용법: python tools/make_move_sounds.py
"""
import wave
from pathlib import Path

import numpy as np

RATE = 44100
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"

# 이름: (진동 [(주파수 Hz, 세기, 울림 ms)], 부딪히는 잡음의 세기, 부딪히는 시간 ms)
STYLES = {
    "crisp": ([(205, .30, 34), (640, .42, 24), (1190, .95, 17), (1960, .80, 11), (2890, .45, 7), (4350, .22, 4)], .55, .25),
    "deep": ([(152, .40, 55), (330, .75, 42), (610, .95, 30), (1050, .70, 19), (1720, .40, 10), (2600, .18, 6)], .34, .5),
    "soft": ([(235, .35, 44), (480, .85, 34), (830, .75, 22), (1310, .30, 12)], .12, 1.4),
}


def hit(modes, noise, contact, seconds=.26, seed=7):
    t = np.arange(int(RATE * seconds)) / RATE
    rng = np.random.default_rng(seed)
    s = np.zeros_like(t)
    for f, a, ms in modes:
        # 세게 부딪힌 직후에는 음이 아주 조금 높다가 제자리로 내려온다.
        phase = 2 * np.pi * f * (t + .0004 * (1 - np.exp(-t / .006)))
        s += a * np.sin(phase + rng.uniform(0, .6)) * np.exp(-t / (ms / 1000))
    n = np.convolve(rng.standard_normal(len(t)), np.ones(3) / 3, "same") * np.exp(-t / .0016)
    s += noise * n
    attack = np.minimum(t / (contact / 1000), 1)
    s *= .5 - .5 * np.cos(np.pi * attack)
    # 판 아랫면에서 되돌아오는 짧은 반사음
    for delay, gain in ((.0071, .16), (.0123, .09)):
        d = int(RATE * delay)
        s[d:] += gain * s[:-d]
    return s


def finish(s, peak):
    s = s - s.mean()
    fade = int(RATE * .02)
    s[-fade:] *= np.linspace(1, 0, fade)
    return s / np.abs(s).max() * peak


def loudness(s):
    """휴대폰 스피커로 들을 때의 크기. 낮은 음은 스피커가 잘 내지 못하므로 덜 쳐서 가장 큰 50ms를 잰다."""
    f = np.fft.rfftfreq(len(s), 1 / RATE)
    s = np.fft.irfft(np.fft.rfft(s) * f ** 2 / (f ** 2 + 500 ** 2), len(s))
    n = int(RATE * .05)
    return np.sqrt(np.convolve(s ** 2, np.ones(n) / n, "valid").max())


def save(name, s):
    OUT.mkdir(parents=True, exist_ok=True)
    with wave.open(str(OUT / f"{name}.wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes((s * 32767).astype("<i2").tobytes())


def main():
    made = {}
    for name, (modes, noise, contact) in STYLES.items():
        place = finish(hit(modes, noise, contact), 1)
        # 말끼리 닿는 소리: 판의 낮은 울림이 없고 더 짧다.
        tap = hit([(f * 1.22, a, ms * .45) for f, a, ms in modes if f > 450], noise * .8, contact, seed=11)
        gap = int(RATE * .062)
        take = np.zeros(len(place) + gap)
        take[:len(tap)] += tap / np.abs(tap).max() * .5
        take[gap:] += place
        made[f"move_{name}"] = place
        made[f"take_{name}"] = finish(take, 1)
    level = min(.89 * loudness(s / np.abs(s).max()) for s in made.values())
    for name, s in made.items():
        save(name, s * level / loudness(s))


if __name__ == "__main__":
    main()
