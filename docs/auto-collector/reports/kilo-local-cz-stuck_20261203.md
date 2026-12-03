# Kilo local-model 報告：Cashzine 卡關／面板修復（2026-12-03）

## 1. 各階段時間與執行狀況

時間為提交時間戳（+0800，僅為完成時間，各階段真正的開始時間未記錄）：

| 階段 | 提交 | 完成時間 | 說明 |
|---|---|---|---|
| S1 | `6c36e87` | 18:02:14 | `findKeepWatching`：廣告關閉確認對話的「继续观看」按鈕 |
| S2 | `e12abf6` | 18:41:25 | `panelAllClaimed`：分層全領完判定，不需固定每日總額 |
| S3 | `0461019` | 18:44:18 | 關閉確認對話中按「继续观看」 |
| S4 | `831bd5b` | 18:45:00 | Cashzine 廣告在自己頁面結束；每支廣告 3 分鐘上限 |
| S5 | `3bce5fc` | 18:45:24 | 回路上卡 2 支廣告後重新開機 |
| S6 | `4b3521c` | 18:52:58 | 「今天做完」旗標（`czDoneKey/czDoneToday`）；Shorts 面板處理（+44 行，9 處修改） |
| S7 | `ae36a91` | 18:53:40 | 版號 bump 69 / 1.2.64，後續為雲端 build 與回報 |

- 上下文壓縮（Compaction）：有 1 次，發生在 S7 期間（S7 步驟 4 失敗後）；本次報告即為壓縮後接續完成。
- 最卡的一步：S7 步驟 4（安裝），因簽章不符無法覆蓋安裝。
- 插入點：S1～S6 所需的全部插入點均已找到，沒有找不到插入點的情況。

## 2. 雲端 build 與單元測試

- Run：https://github.com/wahaha232/reward-ad-guard/actions/runs/47090586672
  - 提交：`ae36a91`（1.2.64 bump）
  - 結果：**passed**（completed，2026-12-03T10:57:48Z），未出現任何 build 失敗，**修復 0 次**。
- 單元測試（test-reports artifact，testDebugUnitTest）：
  - **524 個測試、0 failures、1 ignored（`CashzineRulesTest.realScreenshotsWhenPresent`）、100% successful**，總時間 11.352s。

## 3. APK 下載與安裝

- 下載：`gh run download 47090586672 -n RewardAdGuard-v1.2.64` → `dist/kilo_1.2.64/RewardAdGuard-v1.2.64.apk`（15,710,529 bytes）。
- 校验：`.sha256` 相符，SHA256 = `fd7c4537e06c9438bb1b1ba90d48e5449128529e75777e280c28d94e1c333e6`。
- **安裝：未安裝。**
  - `adb install -r` 失敗：`INSTALL_FAILED_UPDATE_INCOMPATIBLE: Package com.rewardadguard.app signatures do not match previously installed version; ignoring!`
  - 原因：手機上已安裝的版本為 **versionName=1.0.0（versionCode=1，lastUpdateTime=2026-11-01 12:59:32）**，其簽章與雲端 release key 不同，無法覆蓋更新。
  - 解法：先 `adb uninstall com.rewardadguard.app` 再安裝。但這會清掉資料、無障礙授權與電池白名單，屬破壞性操作，**需使用者明確同意後才執行**。
  - 服務綁定狀態：未驗證（因未安裝）。

## 4. 是否改到提示詞以外的地方、不確定的地方

- 已改檔案：僅 S1～S6 各自列出的檔案（CollectorEngine.kt、CashzineRules.kt、findKeepWatching 相關）與 `app/build.gradle.kts` 版號；未改提示詞以外的任何地方，未動 `.gitignore`、workflow 或設定檔。
- 不確定點：
  - 手機上舊版（1.0.0）的簽章本身未直接讀出（dumpsys 輸出因 PowerShell 管線錯誤僅從錯誤訊息中看到 versionName/versionCode/lastUpdateTime），但 install 錯誤已證實簽章不符。
  - 各階段實際耗時只有提交時間戳，無開始時間，無法精確計算每階段duration。
  - 未驗證：uninstall 後重裝時，無障礙服務是否需要重新開啟（HyperOS 更新後不會自動重啟，需開 App 一次）。

## 5. 下次實機要看的紀錄事件

- `ad_keep_watching`
- `ad_ended_own_page`
- `ad_total_cap`
- `cz_home_fresh_restart`
- `cz_shorts_panel_open`
- `cz_reading_all_claimed`／`cz_shorts_all_claimed`（含面板全文）
- `cz_*_all_claimed_skip`

## 6. 結論

第 7 階段完成：1.2.64 已雲端編譯通過、APK 已下載並校验，**但未安裝**——手機上舊版 1.0.0 簽章不同，需先解除安裝再安裝（需使用者同意）。
