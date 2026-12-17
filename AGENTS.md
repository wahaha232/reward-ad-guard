# 給 AI 開發助手（Kilo 等）的專案規則

獎勵廣告守衛（Reward Ad Guard）Android App，套件 `com.rewardadguard.app`，只給擁有者自己用。
回覆與文件一律用**繁體中文**。

## 1. 簽章金鑰（最重要）

手機上的 App 只能用**同一把金鑰**簽章的 APK 覆蓋更新。用錯金鑰只能先移除舊版，這樣會清掉資料、無障礙授權和省電白名單。

- 專用正式版金鑰：`D:\Claude\keystore\rewardadguard-release.jks`（密碼屬性檔：`D:\Claude\keystore\rewardadguard-keystore.properties`）
- 憑證 SHA-256：`49bde8736fe33c85b157ae0b3de1afa0c7ed7e31b8543a829a2caadde58535c0`
- 設定寫在 `local.properties`（不進 git）的 `rewardadguard.signing.*`。
- **新電腦、新 clone 或 worktree 開工前先執行一次：**

  ```powershell
  powershell -ExecutionPolicy Bypass -File TOOLS\setup_signing.ps1
  ```

  腳本會驗證金鑰指紋，再寫入 `local.properties`（缺 `sdk.dir` 也會補上）。
  **這台電腦沒有金鑰檔時，腳本會自動用 GitHub CLI 從擁有者的私人備份 repo 下載到 `D:\Claude\keystore\`**
  （需要先 `gh auth login` 擁有者帳號；`gh auth status` 可檢查）。已存在的檔案不會被覆蓋；加 `-NoDownload` 可關閉下載。
  結束碼：0 成功；2 找不到金鑰檔（含下載失敗、沒有 gh 或未登入）；3 找不到 keytool；4 指紋不符。
- 沒設定時 Gradle 只會印警告，然後改用該電腦自己的 debug 金鑰，**建出來的 APK 裝不上手機**。看到 `rewardadguard.signing.storeFile is not set` 就先跑上面的腳本。
- **禁止**把金鑰檔、`local.properties` 或任何密碼提交到 repo（這個 repo 是公開的）。

## 2. 建置

**優先用 GitHub Actions 雲端建置**（`.github/workflows/release.yml`）：推送到任何分支（docs／*.md 除外）就會自動跑
單元測試＋正式版建置＋簽章指紋檢查，不發版。推送後用 `gh run list --branch <分支> -L 1`、`gh run watch <run-id> --exit-status`
看結果；APK 在該次執行的 Artifacts（`gh run download <run-id> -D build_artifacts`）。雲端用 Actions Secrets 的金鑰，任何電腦都不需要金鑰檔。

本機建置只當備援。路徑含空格，要用 PowerShell 執行 gradlew，並指定 JDK 17：

```powershell
& .\gradlew.bat "-Dorg.gradle.java.home=C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot" testDebugUnitTest assembleRelease --console=plain
```

正式版 APK 輸出在 `app/build/outputs/apk/release/reward-ad-guard-release.apk`。

## 3. 版號規則

- 每次要裝到手機的測試版：`app/build.gradle.kts` 的 versionName 加一個 patch（例如 1.2.27 → 1.2.28），versionCode +1。**先提交再建置**（APK 內含 commit hash）。
- 不可加 `-beta` 這類後綴（UpdateManager.isNewer 會忽略後綴，會擋掉正式版的雲端更新）。

## 4. 正式發行（雲端更新）

只有擁有者同意後才發行：

1. 把開發分支快轉合併到 `main`（版號已調高），並推送。
2. **雲端發行（建議）**：`gh workflow run release.yml -f publish=true -f notes="更新內容"`
   （或推送標籤 `git tag v<versionName> && git push origin v<versionName>`）。GitHub 網頁／手機 GitHub App 的
   Actions → Build & Release → Run workflow 勾選 publish 也可以。工作流程會測試、建置、檢查簽章指紋，通過才建立 Release `v<versionName>`；
   Release 已存在或標籤和 versionName 不一致會停止。用 `gh run watch <run-id> --exit-status` 等結果。
   **本機備援**：在 `main` 上執行 `bash TOOLS/release.sh "更新內容"`（Git Bash；要先設好 `JAVA_HOME`），同樣會檢查簽章。
3. App 內「雲端更新」從 Releases 下載。HyperOS 更新後**不會自動重啟無障礙服務**，要打開 App 一次。

## 5. 手機實測

- 安裝：`adb install -r app\build\outputs\apk\debug\reward-ad-guard-debug.apk`
- **不要用 uiautomator**（會把守衛的無障礙服務踢掉）。看畫面用 `adb exec-out screencap -p`。
- 安裝前先確認沒有收取在跑：`files/collector_runs/` 最新那一輪沒有 `summary.json`，就代表還在進行中。
- debug 指令：`adb shell am start -n com.rewardadguard.app/com.rewardadguard.app.debug.DebugTestActivity -f 0x10008000 --es cmd <指令>`
  （`collector_run --es apps bitwalk --es dryrun true`、`collector_stop`、`collector_resume`、`dump_state`…，詳見 DebugTestActivity.kt）。**不要加 `-S`**。
- 收取紀錄（正式版免 `run-as`）：`adb pull /sdcard/Android/data/com.rewardadguard.app/files/collector_runs .`
- 改完要在手機實測通過，才推送或發行。

## 6. 測試驗證的暫存位置

- 所有測試、驗證、紀錄分析的暫存檔一律放在本專案的 `scratch/`（已在 `.gitignore`，不會提交，graphify 也會略過）。**不要再用 `D:\Claude\scratch`**（2026-12-17 已整合進來並刪除）。
- 建議分類：`scratch/logs_<日期>/`（從手機或 Telegram 拉回的收取紀錄、logcat）、`scratch/apk_<版號>/`（下載的 APK）、`scratch/tools/`（一次性分析腳本）、`scratch/wt_<名稱>/`（`git worktree add` 的分支工作區）。
- 用完的暫存可以直接刪；要保留的分析結果寫成報告放 `docs/`，再提交。
- Git Bash 下 `adb pull /sdcard/...` 要加 `MSYS_NO_PATHCONV=1`。

## graphify

This project has a knowledge graph at graphify-out/ with god nodes, community structure, and cross-file relationships.

When the user types `/graphify`, use the installed graphify skill or instructions before doing anything else.

Rules:
- When graphify-out/graph.json exists, use the graph before your first grep, search or source-file read for a codebase question, and put this rule in every subagent prompt that explores code. For a precise structural lookup, run a terse `file:line` command — `graphify def NAME`, `graphify callers NAME` / `graphify callees NAME` (add `--depth 3` for callers of callers), `graphify chain FROM TO`, `graphify importers FILE`, `graphify tests NAME`, or `graphify outline FILE`; `callers` already cross-checks with rg, so do not grep again to confirm. Use `graphify query "<question>"` for a broad question about how a feature spans files. Read raw files only for the lines these commands point to. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. When the answer is under a Markdown heading, `graphify section "<heading>"` prints that section's text, so the .md need not be opened. These return a scoped subgraph, usually much smaller than GRAPH_REPORT.md or raw grep output.
- Dirty graphify-out/ files are expected after hooks or incremental updates; dirty graph files are not a reason to skip graphify. Only skip graphify if the task is about stale or incorrect graph output, or the user explicitly says not to use it.
- If graphify-out/wiki/index.md exists, use it for broad navigation instead of raw source browsing.
- Read graphify-out/GRAPH_REPORT.md only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
- A committed graphify-out/graph.json is rewritten whole on every build, so a large diff to it in a pull request is expected. Do not flag it as churn or suggest skipping the graph rebuild or its hooks.
