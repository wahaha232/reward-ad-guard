# Kilo 本地模型「切到其他 App 後自動繼續」任務回報（2026-12-03）

## 任務

「切到其他 App」(`user_left_app`) 暫停後自動繼續：

- **A**：使用者回到目標 App，且 5 秒沒碰螢幕 → 自動繼續。
- **B**：停在主畫面、手機沒鎖、不在通話中，且連續 3 分鐘沒碰螢幕 → 自動繼續（引擎會自己打開目標 App）。
- 手機鎖住或通話／響鈴中 → 絕不自動繼續；使用者在用其他 App（非目標 App、非主畫面）→ 絕不自動繼續。

## 改動檔案與內容

1. `app/src/main/java/com/rewardadguard/app/collector/CollectorEnvironment.kt`（+84 / −1）
   - `CollectorInterruption`：新增 `USER_LEFT_IDLE_RESUME_MILLIS = 3L * 60 * 1000`；新增函式 `userLeftResume(keyguardLocked, inCall, front, target, frontIsHome, userLeftAt, lastTouchAt, now): String?`（回傳 `"target_front"`／`"idle_home"`／`null`）。`canAutoResume` **未改**（仍對 `user_left_app` 回傳 false）。
   - `CollectorEnvironment` 建構子：新增 `inCall: () -> Boolean`（依 `AudioManager` mode 判斷通話／響鈴，失敗時 `getOrDefault(true)`）。
   - 新增 `@Volatile private var userLeftAt: Long = 0L`；在所有把 `pauseReason` 設成 `REASON_USER_LEFT` 的地方（`pause()` 的 PAUSE／UPGRADE 分支、`checkInterruptions()` 的 PAUSED 分支）同步設 `userLeftAt = clock()`。
   - 新增私函 `isHome(pkg)`（已知桌面清單 `CollectorRules.isLauncher`，或實際 HOME App）。
   - `checkInterruptions()` 的 PAUSED 分支：在 `userLeftApp` 判斷之後、`canAutoResume` 之前插入 `REASON_USER_LEFT` 自動繼續判斷（`userLeftResume` 回傳非 null 即 `resume()` 並 `log("COLLECTOR_AUTO_RESUME","SUCCESS",...)`）。
2. `app/src/main/java/com/rewardadguard/app/collector/CollectorController.kt`（+1 / −1）
   - `REASON_USER_LEFT` 提示改為：「已暫停：你正在使用其他 App；回到目標 App，或停在桌面 3 分鐘沒操作，會自動繼續」。
3. `app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt`（+1 / −1）
   - `yieldToUser()` 的 `publish(...)` 改為：「你正在使用其他 App，已暫停；回到 ${profile.name} 或停在桌面 3 分鐘會自動繼續，也可以按「繼續」」。其他程式未改。
4. `app/src/test/java/com/rewardadguard/app/collector/CollectorAutoResumeTest.kt`（+52）
   - 檔尾新增類別 `UserLeftAutoResumeTest`（4 個測試：`backInTargetAppResumesAfterFiveQuietSeconds`、`idleHomeResumesOnlyAfterThreeMinutes`、`otherAppLockedOrCallNeverResumes`、`oldRuleStillSaysNoForUserLeft`）。既有測試未改。
5. `app/build.gradle.kts`（+1 / −1）
   - `versionCode` 67 → 68；`versionName` "1.2.62" → "1.2.63"。

## 雲端 Run 結果

- 分支：`feat/auto-resume-user-left`，commit `570f1cd`
- Run 網址：https://github.com/wahaha232/reward-ad-guard/actions/runs/47028369203
- 結果：**通過**（workflow conclusion = `success`，job `build` conclusion = `success`）
- 失敗次數：0；無失敗原因。
- 從 run log 實際驗證：
  - `> Task :app:compileDebugUnitTestKotlin` 已執行（新測試檔編譯成功）
  - `> Task :app:testDebugUnitTest` 已執行（非 UP-TO-DATE）
  - `BUILD SUCCESSFUL in 1m 39s`（unit test 建置）
  - `BUILD SUCCESSFUL in 2m 52s`（release 建置）
  - 測試區段無任何 `FAILED`／失敗輸出。
- 依規格未發版、未合併 main、未安裝到手機（由擁有者先審查分支）。

## 是否改到提示詞以外的地方 / 不確定之處

- 所有改動都在提示詞列出的範圍內（4 個主檔 + 1 個測試檔 + 版號），未動其他檔案。
- commit 訊息字句與提示詞範例略有不同（「after target app return or 3 min idle on home」對「when back in target app or idle on home 3 min」），語意相同。
- 不確定處：下載 run log 時前幾次下載被截斷（ZIP 中央目錄缺失），需改用 `curl` 重新下載才拿到完整檔（33570 bytes）。這是環境／網路問題，非程式問題。
- Gradle plain console 不列印測試用例數量，故無法直接確認「跑了幾個測試」；但測試任務已執行 + `BUILD SUCCESSFUL` 已足以證明所有測試（含新加的）通過。

## 本地模型使用狀況

- 花時間：未知（無實際用量數據，不猜測）。
- 上下文不足／壓縮（Compaction）：無記錄出現（無可靠指標可確認）。
- 最卡的一步：第 6 步「看雲端結果」。run log 是 ZIP，且下載被截斷，我試了多种解壓方式（.NET `ZipFile`、`Expand-Archive`、Python `zipfile`、手動解析 local header + inflate），全部因檔被截斷而失敗，最後改用 `curl` 重新下載完整檔才成功解壓並確認測試通過。這是最耗時、最困擾的部分。
- 說明：本機未安裝 `gh` CLI，故改用 GitHub REST API（以 git credential token 认证）查看 run 狀態並下載 log。
