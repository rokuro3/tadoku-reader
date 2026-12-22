# tadoku-reader

英語多読用の Android アプリ（Kotlin + Jetpack Compose）。概要は README.md。

- ビルドは GitHub Actions（`.github/workflows/build.yml`）。main に push すると `v0.1.<ビルド番号>` のリリース（Latest 扱い）に APK が置かれる。タグとアプリの versionName（`0.1.<ビルド番号>`）を一致させておく（Obtainium がこれで更新を見分ける）。手元に Android SDK は不要
- ビルドが失敗したら、ジョブの注釈（annotations）にコンパイルエラーが出る
- 次に読む英文を作るときは `.claude/skills/tadoku-next-text/SKILL.md`、青空文庫の作品を書き直すときは `.claude/skills/aozora-tadoku/SKILL.md` に従う（仕組みは `docs/next-text.md`）
- 本の難しさの計算は `app/.../data/Level.kt` と `tools/text_level.py` で同じにしておく（片方を変えたらもう片方も）
