"""장군 알림에 쓰는 글자만 담은 작은 글꼴을 만든다.

원본: Noto Serif KR (SIL Open Font License 1.1), fonttools 필요
사용법: python tools/make_call_font.py [가변 글꼴이 있는 폴더]
"""
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

FONTS = Path(sys.argv[1] if len(sys.argv) > 1 else "C:/Windows/Fonts")
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/font"

for source, weight, text, name in [
    ("NotoSerifKR-VF.ttf", 900, "장군!", "check_call"),
]:
    font = instancer.instantiateVariableFont(TTFont(FONTS / source), {"wght": weight})
    options = subset.Options(layout_features=[], name_IDs=[0, 1, 2, 5, 13, 14], notdef_outline=True)
    s = subset.Subsetter(options)
    s.populate(text=text)
    s.subset(font)
    font.save(OUT / f"{name}.ttf")
    print(name, (OUT / f"{name}.ttf").stat().st_size, "바이트")
