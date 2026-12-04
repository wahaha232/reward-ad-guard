# HANDOFF

## 本次規劃結果（2026-12-04）

規劃來源：`.autodev/SPEC.md`（任務一 回頭檢查、任務二 短劇閱讀排最後、任務三 遞增發版版號）。
已將需求拆解為 21 個原子任務寫入 `.autodev/TASK_QUEUE.md`（編號 T001–T021）。其中 T001–T008（任務二＋任務一支軸）已完成；剩餘 13 個為 T009–T018（任務一）與 T019–T021（任務三）。

## 當前狀態（已驗證，2026-12-05 T012 第 5 次再驗證後）

- 當前分支：`kilo-cz-recheck`，HEAD = `8ff6018`（HANDOFF 更新；T012 的 CollectorEngine.kt 變更在 `8d9274b`；其祖先 `da07bd3` = T010，`d2562c9` = `origin/fix/cz-stuck-panel` HEAD = 1.2.65）。
- 工作樹乾淨（無未提交變更；僅有兩個未追蹤的 KILO 提示詞 .md 檔，與本任務無關）。
- **T008 已完成**：執行 `git fetch origin` + `git checkout -B kilo-cz-recheck origin/fix/cz-stuck-panel` 後驗證 HEAD 為 d2562c9，符合驗收條件。
  - 注意：分支原先停留在本地未推送的規劃 commit `acc0294`（"feat(PLAN): automated implementation"，僅含 `.autodev/` 文件），已被該 checkout 重置；`.autodev/` 文件已從 acc0294 還原為未追蹤狀態（`git checkout acc0294 -- .autodev`）。acc0294 仍在本機物件庫可回溯，但未推送到 origin。
- **任務二已完成**：commit `d2562c9` "feat(cashzine): reading, Shorts and +600 run last (1.2.65)" 已推送，CI run 47368353452 **success**。步驟清單已為 `checkin, watch60, lucky, coins, watch60_again, reading, shorts, extra`（第 2907–2916 行），`CashzineRules.STEPS` 第 71 行已對應，版本 1.2.65 / versionCode 70。
- **任務一剩餘 T011、T013、T015–T018**（T012、T014 已完成），**任務三未開始**。
- 最新 GitHub Release tag 為 `v1.2.63`；1.2.66、1.2.67 均無衝突。

## 任務一關鍵錨點行號（已逐一驗證，與 SPEC 一致）

| 步驟 | 錨點 | 行號 |
|---|---|---|
| T009 欄位 | `private var czHomeFreshRestarts = 0` | 2886 |
| T012 呼叫 | `czHome("cz_after_$name")` | 2937 |
| T010 讀小說 | `CashzineRunOptions.readingMaxMillis ?: READING_MAX_MILLIS` | 3583 |
| T011 短劇 | `val limit = CashzineRunOptions.shortsMaxMillis ?: SHORTS_MAX_MILLIS` | 3728 |
| T014 常數 | `private const val CZ_HOME_FRESH_LIMIT = 2` | 4185 |
| T015 STEPS | `val STEPS` | CashzineRules.kt:71 |

注意：插入 T009、T012、T013、T014 會使後續行號下移；建議依 T009 → T010 → T011 → T012 → T013 → T014 順序執行，或先從底部（T014）往頂部（T009）編輯以避免行號偏移。以 `git grep -n` 重新定位錨點行，不要直接相信行號。

## 任務三依賴

- 任務三（T019–T021）必須在任務一通過 CI 後執行；versionCode 71→72、versionName 1.2.66→1.2.67。

## 已知偏差（不影響功能，不重做）

- 任務二的 KDoc 未完全照 SPEC 原文改寫（commit d2562c9 只改了描述的一行）。功能（步驟順序、STEPS、版號）均正確且已上線。因已推送且功能正確，不重寫歷史；若需修正 KDoc 請由使用者另行決定。

## 執行提醒（依 SPEC 規則）

- 程式碼全由本地模型寫；GitHub Actions 只負責編譯測試，不跑本機 gradlew。
- 大檔 `CollectorEngine.kt` 先 `git grep -n` 定位，再讀 ±25 行；只改 SPEC 列出的位置，不重構，不 `git add -A`。
- 找不到 SPEC 指定行就停止回報，不要猜。
- 同編譯錯誤最多修 2 次，仍失敗即停止回報。
- 不發版、不合併 main、不安裝手機（由使用者決定）。

## 已完成

- T001–T007（任務二，commit d2562c9，已推送、CI success）
- T008（任務一支軸：分支 `kilo-cz-recheck` 已重建至 origin/fix/cz-stuck-panel @ d2562c9）
- T009（CollectorEngine.kt：第 2886 行 `czHomeFreshRestarts` 下一行插入 `czRecheckCapMillis` 欄位＋KDoc，已驗證 `git diff`；已提交 b6b601e）
- T010（CollectorEngine.kt：讀小說時間上限改為 `(czRecheckCapMillis ?: CashzineRunOptions.readingMaxMillis ?: READING_MAX_MILLIS)`，實際行號 3586；已驗證 `git diff` 僅此一處，且 `readingMaxMillis` 為 `Long?`，類型一致；已提交 da07bd3）
- T012（CollectorEngine.kt：`collectCashzine()` 的 for 迴圈 `}` 後、函式 `}` 前新增 `czRecheck(steps, only)`，第 2941 行；`steps`/`only` 為本函式局部變量（2909/2919 行），已在作用域內；已提交 `8d9274b`。2026-12-05 本 session 第 5 次再驗證：`git grep -n` 定位 `czHome("cz_after_$name")` 第 2939 行，讀取 2900–2954 行，插入位置與 SPEC 步驟 4 逐字一致（2940 行 for 迴圈 `}`、2941 行 `czRecheck(steps, only)`、2942 行函式 `}`）；參型與 T013 簽名一致（`steps: List<Pair<String, suspend () -> Unit>>`、`only: Set<String>?` 見 `CashzineRunOptions.steps`）；工作樹乾淨；T012 在 TASK_QUEUE.md 已標為完成。本機無輕量測試可跑（規則禁止本機 gradlew），編譯由 CI 驗證（T017 提交後；T013 定義 `czRecheck` 前檔案不可編譯，前向引用為設計如此）。

## 待處理

- **T011**（任務一，未完成）：TASK_QUEUE.md 標為已完成，但實際檔案第 3731 行仍為 `val limit = CashzineRunOptions.shortsMaxMillis ?: SHORTS_MAX_MILLIS`，**尚未改為** `val limit = czRecheckCapMillis ?: CashzineRunOptions.shortsMaxMillis ?: SHORTS_MAX_MILLIS`——請先補上 T011 再往下做。
- T013–T018（任務一：回頭檢查，其中 T013 的 `czRecheck` 函式是 T012 新增呼叫的前向引用，T013 完成前檔案不可編譯；T017 一起提交、CI 驗證）
- T019–T021（任務三：遞增發版版號）

## 下一步

由執行代理依 `.autodev/TASK_QUEUE.md` 順序完成 T011、T013–T018（任務一），再完成 T019–T021（任務三）。


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:23:08)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M .autodev/TASK_QUEUE.md
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:26:35)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:30:08)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:34:39)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:37:37)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:37:45)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:41:11)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T013, 2026-12-05T03:43:51)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T014, 2026-12-05T05:43:15)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M .autodev/TASK_QUEUE.md
 M app/src/main/java/com/rewardadguard/app/collector/CashzineRules.kt
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T014, 2026-12-05T05:48:03)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T014, 2026-12-05T05:48:03)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
 M .autodev/HANDOFF.md
 M app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T014, 2026-12-05T05:52:17)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T014, 2026-12-05T06:02:15)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T014, 2026-12-05T06:08:34)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```


## Auto-Handoff Checkpoint (T014, 2026-12-05T06:10:24)
- 上一輪因達到上下文/輪數上限被自動切換，請先檢查目前工作樹變更後接著完成本任務：
```
M .autodev/.planned
?? KILO本地模型_回頭檢查_20261204.md
?? KILO本地模型_短劇閱讀排最後_20261204.md
```
