# TASK_QUEUE

## 任務二：短劇閱讀排最後（1.2.64 → 1.2.65）

> 已完成（commit d2562c9，已推送 origin/fix/cz-stuck-panel，CI success）。僅作基線記錄，不需再執行。

- [x] T001: 建立分支 `git checkout -B kilo-cz-order origin/fix/cz-stuck-panel`（基線 fix/cz-stuck-panel @ 1.2.64）
- [x] T002: CollectorEngine.kt — 將步驟清單改為 `checkin, watch60, lucky, coins, watch60_again, reading, shorts, extra`（watch60_again 移到 coins 後、reading 前；`extra` 為最後且無尾逗號）
- [x] T003: CollectorEngine.kt — 更新 `collectCashzine()` 上方 KDoc 描述新順序
- [x] T004: CashzineRules.kt — `val STEPS` 改為 `listOf("checkin", "watch60", "lucky", "coins", "watch60_again", "reading", "shorts", "extra")`
- [x] T005: app/build.gradle.kts — versionCode 69→70、versionName "1.2.64"→"1.2.65"
- [x] T006: `git diff --stat` 確認僅改 3 檔；提交 `feat(cashzine): reading, Shorts and +600 run last (1.2.65)`；推送 origin/fix/cz-stuck-panel
- [x] T007: CI 通過（run 47368353452 success）

## 任務一：回頭檢查（1.2.65 → 1.2.66）

> 基線：branch `kilo-cz-recheck` 已存在且位於 d2562c9（= origin/fix/cz-stuck-panel HEAD，1.2.65），工作樹乾淨。以下為剩餘工作。

- [x] T008: 建立分支 — `git checkout -B kilo-cz-recheck origin/fix/cz-stuck-panel`；確認最新 commit 為 `feat(cashzine): reading, Shorts and +600 run last (1.2.65)`（d2562c9），否則停止回報
- [x] T009: CollectorEngine.kt — 在 `czHomeFreshRestarts`（第 2886 行）下一行插入欄位 `private var czRecheckCapMillis: Long? = null`（含 KDoc）
- [x] T010: CollectorEngine.kt — 第 3583 行讀小說時間上限：`(CashzineRunOptions.readingMaxMillis ?: READING_MAX_MILLIS)` → `(czRecheckCapMillis ?: CashzineRunOptions.readingMaxMillis ?: READING_MAX_MILLIS)`（實際行號 3585，因 T009 插入 2 行下移；已驗證 `git diff` 僅此一處，且 `readingMaxMillis` 為 `Long?`，類型一致）
- [x] T011: CollectorEngine.kt — 第 3728 行短劇時間上限整行改為 `val limit = czRecheckCapMillis ?: CashzineRunOptions.shortsMaxMillis ?: SHORTS_MAX_MILLIS`
- [x] T012: CollectorEngine.kt — 第 2937 行 `czHome("cz_after_$name")` 後（for 迴圈 `}` 與函式 `}` 之間）新增 `czRecheck(steps, only)`（實際行號 2939，插入後為 2941；`steps`/`only` 為 `collectCashzine()` 本函式局部變量，已驗證在作用域內；`czRecheck` 函式本任務未定義，由 T013 補上，T017 提交前可編譯）
- [x] T013: CollectorEngine.kt — 依 .autodev/SPEC.md 任務一規格，同時完成兩處修改以確保可立即通過編譯：(1) 在 `collectCashzine()` 結束的 `}` 後（`czRealAd` 的 KDoc `/**` 前）插入完整 `czRecheck` 函式（第 2944–2992 行，與 SPEC 步驟 5 逐字一致）；(2) 在 `CZ_HOME_FRESH_LIMIT`（第 4238 行）下一行插入常數 `CZ_RECHECK_STEP_MILLIS = 5L * 60_000L` 與 `CZ_RECHECK_MAX_MILLIS = 15L * 60_000L`（第 4239–4241 行）。已靜態驗證：`czRecheck` 內所有符號（`awaitRunning`/`czHome`/`czRecordAction`/`saveCurrentScreen`/`activeNow`/`publish`/`rewards`/`errors`/`adTrapped`/`rewardLimit`/`CollectorLimits.hasUserCap`/`recorder.event`/`czRecheckCapMillis`/兩個新常數）均存在且類型一致；本機無 kotlin 編譯器，編譯由 CI 驗證（T017 提交後）
- [x] T014: CashzineRules.kt — `val STEPS` 改為 `listOf("checkin", "watch60", "lucky", "coins", "watch60_again", "reading", "shorts", "extra", "recheck")`（第 71 行，已驗證 `git diff` 僅此一處；`STEPS` 在 app 來源中無其他引用，無需其他檔案連動改動）
- [ ] T015: app/build.gradle.kts — 將 `versionCode` 由 70 改為 71、`versionName` 由 `"1.2.65"` 改為 `"1.2.66"`（確保不與既有 GitHub Release tag 重複）
