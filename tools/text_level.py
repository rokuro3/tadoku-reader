#!/usr/bin/env python3
"""英文の難しさ（TOEIC相当の目安）を、アプリ（Level.kt）と同じ方法で計算する。

使い方: python3 tools/text_level.py ファイル.txt [...]
出力: 語数 / 推定レベル（50点刻み）/ 85%語彙順位 / 平均文長
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
FREQ = os.path.join(HERE, "..", "app", "src", "main", "assets", "freq_en.txt")
RANK = {w: i + 1 for i, w in enumerate(open(FREQ, encoding="utf-8").read().split())}
UNKNOWN = 40000
TOKEN = re.compile(r"[A-Za-z]+(?:['’][A-Za-z]+)*")
TABLE = [(1000, 300), (2000, 400), (3000, 500), (4500, 600), (6500, 730),
         (10000, 850), (20000, 950), (40000, 990)]


def rank_of(w):
    return RANK.get(w) or RANK.get(w.split("'")[0]) or UNKNOWN


def interp(v):
    if v <= TABLE[0][0]:
        return TABLE[0][1]
    for (a, x), (b, y) in zip(TABLE, TABLE[1:]):
        if v <= b:
            return round(x + (y - x) * (v - a) / (b - a))
    return 990


def text_level(text):
    words, sentences, last_end = [], 0, 0
    for m in TOKEN.finditer(text):
        before = text[last_end:m.start()]
        last_end = m.end()
        prev = before.rstrip()[-1:] or (None if not words and sentences == 0 else "a")
        sentence_start = prev is None or prev in '.!?"“”'
        if any(c in ".!?" for c in before):
            sentences += 1
        w = m.group()
        if w[0].isupper() and not sentence_start and w != "I":
            continue  # 固有名詞は除く
        words.append(w.lower().replace("’", "'"))
    if len(words) < 30:
        return None
    windows = [words[i:i + 300] for i in range(0, len(words), 300)]
    windows = [w for w in windows if len(w) >= 100] or [words]
    vs = []
    for win in windows:
        r = sorted(rank_of(t) for t in set(win))
        vs.append(r[max(0, min(len(r) - 1, int(len(r) * 0.85) - 1))])
    vs.sort()
    v = vs[len(vs) // 2]
    avg_len = len(words) / (sentences + 1)
    adj = max(-50.0, min(50.0, (avg_len - 12) * 4))
    raw = max(200, min(990, round(interp(v) + adj))) // 5 * 5
    step50 = max(200, min(990, (raw + 25) // 50 * 50))
    return {"words": len(TOKEN.findall(text)), "level": step50, "vocab85": v, "avg_sentence": round(avg_len, 1)}


if __name__ == "__main__":
    for path in sys.argv[1:]:
        r = text_level(open(path, encoding="utf-8").read())
        print(path, r if r else "短すぎて判定できません（30語以上必要）")
