"""生成 Eric输入法 日语假名方案的 Rime 词典 jp_kana.dict.yaml（罗马字 → 平假名）。
用法：python -I gen_kana.py <输出文件>
"""
import sys

BASE = """
a あ|i い|u う|e え|o お
ka か|ki き|ku く|ke け|ko こ
sa さ|shi し|si し|su す|se せ|so そ
ta た|chi ち|ti ち|tsu つ|tu つ|te て|to と
na な|ni に|nu ぬ|ne ね|no の
ha は|hi ひ|fu ふ|hu ふ|he へ|ho ほ
ma ま|mi み|mu む|me め|mo も
ya や|yu ゆ|yo よ
ra ら|ri り|ru る|re れ|ro ろ
wa わ|wo を
ga が|gi ぎ|gu ぐ|ge げ|go ご
za ざ|ji じ|zi じ|zu ず|ze ぜ|zo ぞ
da だ|di ぢ|du づ|de で|do ど
ba ば|bi び|bu ぶ|be べ|bo ぼ
pa ぱ|pi ぴ|pu ぷ|pe ぺ|po ぽ
vu ゔ
kya きゃ|kyu きゅ|kyo きょ
sha しゃ|shu しゅ|sho しょ|sya しゃ|syu しゅ|syo しょ|she しぇ
cha ちゃ|chu ちゅ|cho ちょ|cya ちゃ|cyu ちゅ|cyo ちょ|tya ちゃ|tyu ちゅ|tyo ちょ|che ちぇ
nya にゃ|nyu にゅ|nyo にょ
hya ひゃ|hyu ひゅ|hyo ひょ
mya みゃ|myu みゅ|myo みょ
rya りゃ|ryu りゅ|ryo りょ
gya ぎゃ|gyu ぎゅ|gyo ぎょ
ja じゃ|ju じゅ|jo じょ|je じぇ|jya じゃ|jyu じゅ|jyo じょ|zya じゃ|zyu じゅ|zyo じょ
bya びゃ|byu びゅ|byo びょ
pya ぴゃ|pyu ぴゅ|pyo ぴょ
dya ぢゃ|dyu ぢゅ|dyo ぢょ
fa ふぁ|fi ふぃ|fe ふぇ|fo ふぉ
thi てぃ|dhi でぃ|twu とぅ|dwu どぅ
wi うぃ|we うぇ
va ゔぁ|vi ゔぃ|ve ゔぇ|vo ゔぉ
tsa つぁ|kwa くぁ|gwa ぐぁ
"""

SMALL = """
xa ぁ|la ぁ|xi ぃ|li ぃ|xu ぅ|lu ぅ|xe ぇ|le ぇ|xo ぉ|lo ぉ
xya ゃ|lya ゃ|xyu ゅ|lyu ゅ|xyo ょ|lyo ょ
xtu っ|ltu っ|xtsu っ|ltsu っ|xwa ゎ|lwa ゎ
"""


def parse(block):
    out = []
    for line in block.strip().splitlines():
        for item in line.split("|"):
            code, kana = item.split()
            out.append((code, kana))
    return out


def main():
    base = parse(BASE)
    entries = []
    for code, kana in base:
        entries.append((kana, code, 100))
    # 促音：子音を重ねる（kka → っか、cchi/tchi → っち）
    for code, kana in base:
        c = code[0]
        if c in "kstcghzjdbpfmyrwv":
            entries.append(("っ" + kana, c + code, 90))
        if code.startswith("ch"):
            entries.append(("っ" + kana, "t" + code, 90))
    for code, kana in parse(SMALL):
        entries.append((kana, code, 80))
    # 撥音と長音
    # nn 的权重要比「n + na 行」低，konnichiha 才会切成 こ ん に ち は 而不是 こ ん い ち は
    entries += [("ん", "nn", 20), ("ん", "n'", 100), ("ん", "n", 40), ("ー", "-", 100)]

    seen = set()
    lines = []
    for kana, code, weight in entries:
        if (kana, code) in seen:
            continue
        seen.add((kana, code))
        lines.append(f"{kana}\t{code}\t{weight}")

    header = """# Rime dictionary
# encoding: utf-8
#
# Eric输入法：日语罗马字 → 平假名（片假名由 lua 过滤器转换）
# 由 gen_kana.py 生成，请勿手改

---
name: jp_kana
version: "2026.11.24"
sort: by_weight
use_preset_vocabulary: false
...

"""
    with open(sys.argv[1], "w", encoding="utf-8", newline="\n") as f:
        f.write(header + "\n".join(lines) + "\n")
    print(len(lines), "entries")


if __name__ == "__main__":
    main()
