# SPEC - reward-ad-guard

## 需求

### 任務一：回頭檢查
# CASHZINE：整個 App 回頭檢查漏收的獎勵 — 本地模型提示詞（2026-12-04）

> 用法：**先做完**「KILO本地模型_短劇閱讀排最後_20261204.md」（1.2.65），再在 Kilo 開**新對話**，把下面「提示詞」整段貼上。

---

## 提示詞

任務：守衛 App 的 CASHZINE 收取，在所有步驟做完之後，**回頭把 CASHZINE 全部步驟再檢查一次**（簽到、+60、轉盤、首頁金幣、看小說、短劇、+600），把第一輪漏掉的獎勵補收。

### 規則（必守）

1. 繁體中文回覆。
2. **禁止使用雲端 AI 寫程式**：程式碼全部由你（本地模型）自己寫；不切換雲端模型、不叫雲端 coding agent／子代理（Kilo Cloud Agent、Copilot coding agent、Codex、Jules、Claude 等）、不交給其他 AI。GitHub Actions 只編譯測試，不算雲端 coding。
3. **不要在本機執行 gradlew**：編譯和單元測試在 GitHub Actions（推送就會自動跑）。
4. **絕不讀整個大檔**：`CollectorEngine.kt` 有 4,100 多行。一律先 `git grep -n "<關鍵字>" -- <檔案>` 找行號，再只讀附近 ±25 行。
5. 只改下面列出的地方，不要順手重構。不要 `git add -A`／`git add .`。
6. 可能在 worktree 裡：不要 `git checkout main`。
7. 插入的程式碼照抄（縮排 4 個空格，和周圍對齊）。找不到提示詞說的那一行，**停下來回報**，不要猜。

檔案縮寫：
- `ENG` = `app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt`
- `CZR` = `app/src/main/java/com/rewardadguard/app/collector/CashzineRules.kt`

### 設計（為什麼這樣寫）

- 每個步驟函式本來就會自己判斷「不用做」：簽到已簽→跳過、+60 冷卻中→跳過、轉盤不在時段→跳過、首頁沒金幣→結束、看小說／短劇今天做完旗標→跳過、沒影片→跳過。所以回頭時直接**把同一份步驟清單再跑一次**，做過的會很快跳過。
- 看小說、短劇如果還沒做完，回頭時**每項最多 5 分鐘**；整個回頭檢查**最多 15 分鐘**。
- 只回頭**一次**；`watch60_again` 不重複跑（`watch60` 已經在清單裡）。
- 測試只跑部分步驟時（`CashzineRunOptions.steps` 不是 null），除非清單裡有 `recheck`，否則不回頭。

### 步驟 0：建立分支

```
git fetch origin
git checkout -B kilo-cz-recheck origin/fix/cz-stuck-panel
git log --oneline -1
```

最新一筆必須是 `feat(cashzine): reading, Shorts and +600 run last (1.2.65)`。不是就停下來回報（代表前一份提示詞還沒做完）。

### 步驟 1：ENG 新增欄位

`git grep -n "private var czHomeFreshRestarts" -- <ENG>`（約 2886 行），在**這一行的下一行**插入：

```kotlin
    /** Time cap for reading and Shorts during the look-back pass; null = normal run. */
    private var czRecheckCapMillis: Long? = null
```

### 步驟 2：ENG 看小說的時間上限

`git grep -n "CashzineRunOptions.readingMaxMillis ?: READING_MAX_MILLIS" -- <ENG>`（約 3583 行），把那一行的

```kotlin
(CashzineRunOptions.readingMaxMillis ?: READING_MAX_MILLIS)
```

改成

```kotlin
(czRecheckCapMillis ?: CashzineRunOptions.readingMaxMillis ?: READING_MAX_MILLIS)
```

（只改括號內，整行其他部分不動。）

### 步驟 3：ENG 短劇的時間上限

`git grep -n "val limit = CashzineRunOptions.shortsMaxMillis" -- <ENG>`（約 3728 行），整行改成：

```kotlin
        val limit = czRecheckCapMillis ?: CashzineRunOptions.shortsMaxMillis ?: SHORTS_MAX_MILLIS
```

### 步驟 4：ENG 在 collectCashzine 最後呼叫回頭檢查

`git grep -n "czHome(\"cz_after_\$name\")" -- <ENG>`（約 2937 行），讀附近 ±10 行。現在長這樣：

```kotlin
            if (!awaitRunning() || adTrapped) break
            czHome("cz_after_$name")
        }
    }
```

改成（在 for 迴圈的 `}` 和函式的 `}` 中間加一行）：

```kotlin
            if (!awaitRunning() || adTrapped) break
            czHome("cz_after_$name")
        }
        czRecheck(steps, only)
    }
```

### 步驟 5：ENG 新增 czRecheck 函式

緊接在步驟 4 那個 `collectCashzine()` 函式結束的 `}` **之後**（下一個函式 `czRealAd` 的 KDoc `/**` 之前），插入一個空行和下面整段：

```kotlin
    /**
     * One look back over the whole Cashzine run (user, 2026-12-04): a step can
     * miss its reward (no video for a while, an error, a coin that came later,
     * Lucky Draw left early, +60 still cooling). Every step guards itself
     * (done today, cooldown, session hours, no coins, no video), so done steps
     * pass quickly; reading and Shorts get at most [CZ_RECHECK_STEP_MILLIS]
     * each, and the whole pass stops after [CZ_RECHECK_MAX_MILLIS].
     */
    private suspend fun czRecheck(steps: List<Pair<String, suspend () -> Unit>>, only: Set<String>?) {
        if (only != null && "recheck" !in only) return
        if (!awaitRunning() || adTrapped) return
        if (CollectorLimits.hasUserCap(rewardLimit) && rewards >= rewardLimit) return
        val started = activeNow()
        val before = rewards
        recorder.event("cz_recheck_start", fields = mapOf("rewards" to rewards))
        publish("CASHZINE：回頭檢查有沒有漏收的獎勵")
        czRecheckCapMillis = CZ_RECHECK_STEP_MILLIS
        try {
            for ((name, step) in steps) {
                if (name.endsWith("_again")) continue
                if (only != null && name !in only) continue
                if (!awaitRunning() || adTrapped) break
                if (CollectorLimits.hasUserCap(rewardLimit) && rewards >= rewardLimit) break
                if (activeNow() - started >= CZ_RECHECK_MAX_MILLIS) {
                    recorder.event("cz_recheck_time_cap", fields = mapOf("step" to name))
                    break
                }
                val stepBefore = rewards
                czRecordAction("CZ_STEP", "step=recheck_$name rewards=$rewards")
                try {
                    step()
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    errors++
                    recorder.event("cz_step_error", message = "recheck_$name ${t::class.java.simpleName}: ${t.message}")
                    saveCurrentScreen("cz_recheck_${name}_error")
                }
                recorder.event("cz_recheck_step", fields = mapOf("step" to name, "gained" to rewards - stepBefore))
                if (!awaitRunning() || adTrapped) break
                czHome("cz_after_recheck_$name")
            }
        } finally {
            czRecheckCapMillis = null
        }
        recorder.event(
            "cz_recheck_end",
            fields = mapOf("gained" to rewards - before, "seconds" to (activeNow() - started) / 1000)
        )
    }
```

### 步驟 6：ENG 新增常數

`git grep -n "private const val CZ_HOME_FRESH_LIMIT" -- <ENG>`（約 4185 行），在**這一行的下一行**插入：

```kotlin
        /** Look-back pass (2026-12-04): reading and Shorts each, and the whole pass. */
        private const val CZ_RECHECK_STEP_MILLIS = 5L * 60_000L
        private const val CZ_RECHECK_MAX_MILLIS = 15L * 60_000L
```

### 步驟 7：CZR 的 STEPS

`git grep -n "val STEPS" -- <CZR>`，整行改成：

```kotlin
    val STEPS = listOf("checkin", "watch60", "lucky", "coins", "watch60_again", "reading", "shorts", "extra", "recheck")
```

### 步驟 8：版號

`app/build.gradle.kts`：
- `versionCode = 70` → `versionCode = 71`
- `versionName = "1.2.65"` → `versionName = "1.2.66"`

### 步驟 9：檢查、提交、推送

```
git diff --stat
```

應該只有 3 個檔案：`CollectorEngine.kt`、`CashzineRules.kt`、`app/build.gradle.kts`。多出別的就停下來回報。

```
git add app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt app/src/main/java/com/rewardadguard/app/collector/CashzineRules.kt app/build.gradle.kts
git commit -m "feat(cashzine): one look-back pass over every step for missed rewards (1.2.66)"
git push origin HEAD:fix/cz-stuck-panel
```

### 步驟 10：等雲端編譯

```
gh run list --branch fix/cz-stuck-panel -L 1
gh run watch <run-id> --exit-status
```

只等一次，不要反覆輪詢。失敗用 `gh run view <run-id> --log-failed` 看原因，修正後再推送；同樣的錯修 2 次還不過就停下來回報。常見編譯錯誤：
- `Unresolved reference`：名字打錯，對照本提示詞重抄。
- `rewards - stepBefore` 型別不符：回報實際錯誤訊息，不要自己改設計。

### 步驟 11：回報

回報：commit 編號、CI 結果、改了哪些行。**不要發版、不要合併 main、不要安裝手機**（使用者決定）。

---

## 給使用者的說明

- 新的完整順序：簽到 → +60 → 轉盤 → 首頁金幣 → +60 再一次 → 看小說 → 短劇 → +600 → **回頭檢查（以上全部再看一次）**。
- 回頭時會補到的情況：
  - **+60**：看小說／短劇那段時間過後冷卻到期 → 第二次 +60 在這裡收到。
  - **首頁金幣**：後來才冒出的金幣。
  - **轉盤**：中途被帶離輪盤、還有剩餘次數的。
  - **簽到**：第一次沒影片或出錯的。
  - **看小說／短劇**：沒做完的再各補最多 5 分鐘。
  - **+600**：前面才存滿、還沒領的。
- 時間成本：全部都做過時，回頭大約 1～3 分鐘（每項開頁看一下就跳過）；最多 15 分鐘。
- App 回報「今天沒影片了」（連續 2 次）時，有廣告的項目在回頭時也會跳過。
- 紀錄新事件：`cz_recheck_start`、`cz_recheck_step`（每步補到幾個 `gained`）、`cz_recheck_time_cap`、`cz_recheck_end`（總共補到幾個、花幾秒）→ 跑幾天後看紀錄，就知道回頭檢查值不值得留。
- 電腦測試腳本 `cz_quick.cmd` 的預設步驟沒有 `recheck`，不會回頭；要測回頭就用 `-Steps ...,recheck`。


---

### 任務二：短劇閱讀排最後
# CASHZINE：短劇＋看小說（含 +600）排到最後 — 本地模型提示詞（2026-12-04）

> 用法：在 Kilo（本地模型）開**新對話**，把下面「提示詞」整段貼上。只有一個階段。

---

## 提示詞

任務：守衛 App 的 CASHZINE 收取，把「看小說、短劇、+600 額外獎勵」排到 CASHZINE 的最後，其他獎勵（簽到、+60、轉盤、首頁金幣）全部先收完。

### 規則（必守）

1. 繁體中文回覆。
2. **禁止使用雲端 AI 寫程式**：程式碼全部由你（本地模型）自己寫；不切換雲端模型、不叫雲端 coding agent／子代理（Kilo Cloud Agent、Copilot coding agent、Codex、Jules、Claude 等）、不交給其他 AI。GitHub Actions 只編譯測試，不算雲端 coding。
3. **不要在本機執行 gradlew**：編譯和單元測試在 GitHub Actions（推送就會自動跑）。
4. **絕不讀整個大檔**：`CollectorEngine.kt` 有 4,100 多行。一律先 `git grep -n "<關鍵字>" -- <檔案>` 找行號，再只讀附近 ±25 行。
5. 只改下面列出的地方，不要順手重構。不要 `git add -A`／`git add .`。
6. 可能在 worktree 裡：不要 `git checkout main`。
7. 找不到提示詞說的那一行，**停下來回報**，不要猜。

### 步驟 0：建立分支

```
git fetch origin
git checkout -B kilo-cz-order origin/fix/cz-stuck-panel
```

（以 `fix/cz-stuck-panel` 為基底，手機上的 1.2.64 就是這個分支，還沒合併 main。）

### 步驟 1：改 CollectorEngine.kt 的步驟順序

檔案：`app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt`

`git grep -n "watch60_again" -- <檔案>` 找到 `collectCashzine()` 裡的清單（約 2907 行），目前是：

```kotlin
        val steps: List<Pair<String, suspend () -> Unit>> = listOf(
            "checkin" to { czCheckIn() },
            "watch60" to { czWatch60() },
            "lucky" to { czLuckyDraw() },
            "coins" to { czCoins() },
            "reading" to { czReading() },
            "shorts" to { czShorts() },
            "extra" to { czExtraRewards() },
            "watch60_again" to { czWatch60() }
        )
```

改成（把 `watch60_again` 移到 `coins` 後面、`reading` 前面；其餘順序不變）：

```kotlin
        val steps: List<Pair<String, suspend () -> Unit>> = listOf(
            "checkin" to { czCheckIn() },
            "watch60" to { czWatch60() },
            "lucky" to { czLuckyDraw() },
            "coins" to { czCoins() },
            "watch60_again" to { czWatch60() },
            // Reading, Shorts and their +600 go last (user, 2026-12-04):
            // every other Cashzine reward is collected before them.
            "reading" to { czReading() },
            "shorts" to { czShorts() },
            "extra" to { czExtraRewards() }
        )
```

注意：最後一行 `"extra" to { czExtraRewards() }` 後面**沒有逗號**。

同一個函式上方的 KDoc 註解（約 2900～2905 行，開頭 `Cashzine's own run (2026-11-23)`）改成：

```kotlin
    /**
     * Cashzine's own run: check-in, the hourly +60 ad, Lucky Draw (in its four
     * sessions), the floating home coins with their double ad, +60 again if its
     * hour has passed; then, last of all (user, 2026-12-04), reading, Shorts and
     * their extra +600.
     * One step failing never stops the others; each ends on the home tab.
     */
```

### 步驟 2：改 CashzineRules.kt 的 STEPS

檔案：`app/src/main/java/com/rewardadguard/app/collector/CashzineRules.kt`

`git grep -n "val STEPS" -- <檔案>`（約 71 行），改成：

```kotlin
    val STEPS = listOf("checkin", "watch60", "lucky", "coins", "watch60_again", "reading", "shorts", "extra")
```

### 步驟 3：版號

檔案：`app/build.gradle.kts`

- `versionCode = 69` → `versionCode = 70`
- `versionName = "1.2.64"` → `versionName = "1.2.65"`

### 步驟 4：檢查、提交、推送

```
git diff --stat
```

應該只有 3 個檔案：`CollectorEngine.kt`、`CashzineRules.kt`、`app/build.gradle.kts`。多出別的檔案就停下來回報。

```
git add app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt app/src/main/java/com/rewardadguard/app/collector/CashzineRules.kt app/build.gradle.kts
git commit -m "feat(cashzine): reading, Shorts and +600 run last (1.2.65)"
git push origin HEAD:fix/cz-stuck-panel
```

### 步驟 5：等雲端編譯

```
gh run list --branch fix/cz-stuck-panel -L 1
gh run watch <run-id> --exit-status
```

只等一次，不要反覆輪詢。失敗就 `gh run view <run-id> --log-failed` 看原因，修正後再推送；同樣的錯修 2 次還不過就停下來回報。

### 步驟 6：回報

回報：commit 編號、CI 結果（通過／失敗＋原因）、改了哪幾行。**不要發版、不要合併 main、不要安裝手機**（由使用者決定）。

---

## 給使用者的說明

- 新順序：簽到 → +60 → 轉盤 → 首頁金幣 → +60 再一次 → **看小說 → 短劇 → +600**。
- 「+60 再一次」原本放最後，是為了等看小說的 45 分鐘過後冷卻到期；移到看小說前面後，它通常還在冷卻中、會直接跳過（不花時間），等於一輪只收一次 +60。
- 只動 CASHZINE 內部順序；全部 App 的順序（CASHZINE 第一）不變。
- 電腦測試腳本 `cz_test.ps1 -Steps` 用的名稱沒變，不需要改。


---

### 任務三：遞增發版版號（最後執行）
- 在任務一與任務二完成並通過測試後，將 pp/build.gradle.kts 的 ersionCode 加 1，並將 ersionName 尾碼遞增 1（確保不與既有 GitHub Release tag 重複）。