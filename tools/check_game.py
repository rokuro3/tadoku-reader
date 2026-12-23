#!/usr/bin/env python3
"""ゲームブック（docs/next-text.md）のつながり・道ごとの語数・レベルを確かめる。

使い方: python3 tools/check_game.py ファイル.txt
"""
import re
import sys

from text_level import text_level

WORD = re.compile(r"[A-Za-z]+(?:['’\-][A-Za-z]+)*")


def parse(text):
    scenes, cur = {}, None
    for line in map(str.strip, text.lstrip("\ufeff").splitlines()):
        if m := re.fullmatch(r"==\s*([A-Za-z0-9_-]+)\s*==", line):
            if m[1] in scenes:
                sys.exit(f"同じ名前の場面があります: {m[1]}")
            cur = scenes[m[1]] = {"text": [], "choices": [], "ending": None}
        elif cur is None:
            continue
        elif m := re.fullmatch(r"->\s*([A-Za-z0-9_-]+)\s*:\s*(.+)", line):
            cur["choices"].append((m[1], m[2]))
        elif m := re.fullmatch(r"結末\s*[:：]\s*(.+)", line):
            cur["ending"] = m[1]
        else:
            cur["text"].append(line)
    return scenes


def main(path):
    scenes = parse(open(path, encoding="utf-8").read())
    errors = [] if scenes else ["場面がありません"]
    for name, s in scenes.items():
        s["plain"] = "\n".join(s["text"] + [c for _, c in s["choices"]])
        s["words"] = len(WORD.findall(s["plain"]))
        errors += [f"{name}: 行き先がありません → {t}" for t, _ in s["choices"] if t not in scenes]
        if bool(s["choices"]) == bool(s["ending"]):
            errors.append(f"{name}: 選択肢か結末のどちらか一方が必要です")
        if s["words"] == 0:
            errors.append(f"{name}: 本文がありません")
    if errors:
        sys.exit("\n".join(errors))

    routes, reached = [], set()

    def walk(name, path):
        if name in path:
            sys.exit("道が輪になっています: " + " → ".join(path + [name]))
        path = path + [name]
        reached.add(name)
        if scenes[name]["ending"]:
            routes.append(path)
        for t, _ in scenes[name]["choices"]:
            walk(t, path)

    walk(next(iter(scenes)), [])
    if lost := set(scenes) - reached:
        sys.exit("たどり着けない場面: " + ", ".join(sorted(lost)))
    print("場面:", ", ".join(f"{n}({s['words']})" for n, s in scenes.items()))
    for r in routes:
        print(f"{sum(scenes[n]['words'] for n in r)}語  {' → '.join(r)}  [{scenes[r[-1]]['ending']}]")
    print("合計", sum(s["words"] for s in scenes.values()), "語 / 結末", sum(bool(s["ending"]) for s in scenes.values()))
    print(text_level("\n\n".join(s["plain"] for s in scenes.values())))


if __name__ == "__main__":
    main(sys.argv[1])
