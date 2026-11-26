"""
Eric输入法 v1.2：筛掉雾凇词库里太冷门生僻的词。

读 plugin/rime/src/main/cpp/rime-ice/cn_dicts（子模块，不改），把筛过的词库写到
plugin/rime/src/main/cpp/eric/cn_dicts，CMake 打包时用这份代替雾凇原版。
文件名不变（tencent.dict.yaml 等），rime_ice.dict.yaml 的 import_tables 不用改。

规则（阈值见下面的常量，依据见 doc/需求与技术方案.md「v1.2 实现要点」）：
1. 单字（8105 字表）全部保留。
2. base：词频权重 < BASE_MIN_WEIGHT 的多字词删掉。
3. 含生僻字的多字词：词里最冷的那个字在 8105 字表里的字频 < RARE_CHAR_WEIGHT，
   且词本身权重 < RARE_CHAR_KEEP_WEIGHT 的删掉（如 苷元、蛱蝶）。ext / tencent 没有词频，一律按这条删。
4. tencent（腾讯词向量，98 万条，全是权重 100，人名、短语拼接很多）：DROP_TENCENT 为真时整个清空，
   只留文件头，否则只按规则 3 筛。
5. ext（雾凇扩展词库，全是权重 100）：按规则 3 筛。
6. KEEP_WORDS 里的词无论如何保留。

用法：python scripts/eric_filter_dicts.py   （改完阈值重跑一遍，然后重新构建）
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "plugin/rime/src/main/cpp/rime-ice/cn_dicts")
DST = os.path.join(ROOT, "plugin/rime/src/main/cpp/eric/cn_dicts")

BASE_MIN_WEIGHT = 100
RARE_CHAR_WEIGHT = 500
RARE_CHAR_KEEP_WEIGHT = 5000
# 字表里权重被雾凇人为压低的字（多音字注音技巧，如「俩」lia 99 / liang 1），但其实常用：
# 在 base 里出现的词权重加起来 ≥ 这个数就不当生僻字
RARE_CHAR_EXEMPT_SUM = 200000
DROP_TENCENT = True
# 权重偏低但常用、按规则会被误删的词
KEEP_WORDS = {"菏泽"}


def split_dict(path):
    """返回 (文件头行列表, 词条行列表)；文件头到 '...' 为止"""
    head, body = [], []
    in_body = False
    with open(path, encoding="utf-8") as f:
        for line in f:
            if in_body:
                body.append(line)
            else:
                head.append(line)
                in_body = line.startswith("...")
    return head, body


def parse(line):
    if not line.strip() or line.startswith("#"):
        return None, None
    p = line.rstrip("\n").split("\t")
    try:
        w = int(p[-1]) if len(p) > 1 else None
    except ValueError:
        w = None
    return p[0], w


def main():
    os.makedirs(DST, exist_ok=True)
    char_weight = {}
    _, body = split_dict(os.path.join(SRC, "8105.dict.yaml"))
    for line in body:
        c, w = parse(line)
        if c:
            char_weight[c] = max(char_weight.get(c, 0), w or 0)

    char_sum = {}
    for line in split_dict(os.path.join(SRC, "base.dict.yaml"))[1]:
        word, w = parse(line)
        if word:
            for c in set(word):
                char_sum[c] = char_sum.get(c, 0) + (w or 0)

    def char_score(c):
        return RARE_CHAR_WEIGHT if char_sum.get(c, 0) >= RARE_CHAR_EXEMPT_SUM else char_weight.get(c, 0)

    def min_char(word):
        return min(char_score(c) for c in word)

    for name in sorted(os.listdir(SRC)):
        if not name.endswith(".dict.yaml"):
            continue
        head, body = split_dict(os.path.join(SRC, name))
        stem = name[: -len(".dict.yaml")]
        kept, dropped = [], 0
        for line in body:
            word, w = parse(line)
            if word is None or len(word) < 2 or word in KEEP_WORDS or stem in ("8105", "41448", "others"):
                kept.append(line)
                continue
            drop = False
            if stem == "tencent" and DROP_TENCENT:
                drop = True
            elif stem == "base" and w is not None and w < BASE_MIN_WEIGHT:
                drop = True
            elif min_char(word) < RARE_CHAR_WEIGHT and (stem != "base" or (w or 0) < RARE_CHAR_KEEP_WEIGHT):
                drop = True
            if drop:
                dropped += 1
            else:
                kept.append(line)
        note = f"# Eric输入法：由 scripts/eric_filter_dicts.py 从雾凇原版筛出，删了 {dropped} 条生僻词，不要手改\n"
        with open(os.path.join(DST, name), "w", encoding="utf-8", newline="\n") as f:
            f.write(note)
            f.writelines(head)
            f.writelines(kept)
        print(f"{name}: 保留 {sum(1 for l in kept if parse(l)[0])}，删除 {dropped}")


if __name__ == "__main__":
    sys.exit(main())
