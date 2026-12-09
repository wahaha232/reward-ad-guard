# AAA Earn App（Mode Earn App）加入獎勵守衛可行性評估報告

- **評估日期**：2026-12-10
- **評估對象**：AAA Earn App（Mode Earn App）
- **套件名稱 / 版本**：`us.current.android` v1.381.0（Basic Plan）
- **實測環境**：POCO X6 Pro 5G（Android 16 / HyperOS）

---

## 一、結論摘要

**技術上可行，但投報率極低，不建議列為優先開發或加入「全部收取」預設清單。**

- 以最划算的 PayPal \$1.00（10,400 Points）計算，每看 1 支 30 秒獎勵廣告（1–2 Points）僅值約 **NT\$0.003–0.006**（約需觀看 5,200–10,400 支廣告才能兌換 \$1 美元）。
- 建議**不加入守衛**（方案 A）；若僅為把現有餘額湊至下一個兌換門檻，只建議實作**極簡手動模式**（方案 B：`includeInAll = false`，只做簽到 + 固定上限影片）。

---

## 二、App 獎勵規則實測盤點

### 1. 每日簽到與每日任務（Daily Streak & Daily Missions）

- **Daily App Check-in / Daily Streak**：每日開啟 App 自動入帳 **+1 Point**（7 天週期循環）。
- **Daily Missions（共 5 項）**：完成各項除任務本身點數外可獲額外 Bonus，**全部完成再加送 +4 Points**：

| 任務項目 | 目標 | 額外 Bonus |
|---|---|---:|
| Charge for 15min | 0/900 秒 | +1 |
| Do any 1 Game or Offer | 0/1 | +3 |
| Play 5 Songs | 0/5 | +1 |
| Read 25 Articles | 0/25 | +2 |
| Watch 2 Videos | 0/2 | +1 |
| **全部完成額外獎勵** | 5/5 | **+4** |

- 全部完成合計 **12 Bonus Points / 天**。

### 2. 主要賺點模式（Modes）

- **Rewarded Video（看廣告影片）**：依 Wallet 紀錄每支約 **1–2 Points**（入口：主畫面 `Videos` 或右側浮動金幣播放鈕）。
- **Music（聽音樂）**：目前速率 **0.06 Points/Min**，需消耗「音樂賺點時間（Music Earning Time）」，可透過以下活動補充時數：
  - Watch a Video：最高 `+20 mins`
  - Read Articles / News：最高 `+30 mins`
  - Charge 1 Hour：最高 `+45 mins`
  - Take a Survey：最高 `+1 hour`
  - Play a Game：最高 `+5 hours`
  - Do an Offer：最高 `+5 hours`
- **News（閱讀新聞）**：標示 **3X** 加成；Media 頁支援聽音樂與閱讀新聞同步疊加。
- **Surveys（問卷）**：標示 **1.3X** 加成。
- **Games / Offers**：Playtime / Adjoe 任務牆與遊戲里程碑。
- **其他**：開屏 Email 活動（`SEND THE EMAIL` 可領 50 Free Points）、Crypto Club Wallet 的 `$EARNM` 轉換。

### 3. 兌換門檻（Redeem — PayPal）

| 兌換金額 | 所需點數 | 換算成本（點 / 美元） |
|---|---:|---:|
| \$0.10 | 2,600 | 26,000 |
| \$0.25 | 4,200 | 16,800 |
| \$0.50 | 6,700 | 13,400 |
| \$1.00 | 10,400 | 10,400 |

（註：付費方案 `Earn Club` 為 27¢/day，主打點數與兌換 2X 加速。）

---

## 三、投報率（ROI）試算

以最佳兌換率 **\$1.00 = 10,400 Points**（104 Points ≈ \$0.01 ≈ NT\$0.32）估算：

- **1 支 30 秒獎勵廣告（1–2 pts）**：約 **NT\$0.003–0.006**
- **聽 1 小時音樂（3.6 pts）**：約 **NT\$0.011**
- **每日簽到 + 2 支影片 + 25 篇新聞**：合計約 **10–30 pts / 天**（約 **NT\$0.03–0.09 / 天**）

與獎勵守衛目前支援的 Cashzine / BitWalk / HAHAGO / LINE 散步趣相比，單位時間與電量收益差距超過一個量級。

---

## 四、技術可行性與架構相容性

### 1. 各任務可行性評估

| 任務 | 技術可行性 | 預估工時 | 說明 |
|---|---|---|---|
| **Daily Check-in / Streak** | 極高 | 低 | 開啟 App 並關閉開屏彈窗／廣告即可自動入帳 |
| **Rewarded Video** | 高 | 低–中 | 內建 AdMob、AppLovin、IronSource、Vungle、Bigo、Mintegral、Meta Audience Network、Chartboost，皆與守衛現有廣告引擎相容 |
| **News（看新聞）** | 中 | 中（需獨立 flow） | 類似 Cashzine 閱讀流程，但需額外處理贊助廣告文章與外跳網頁 |
| **Music（聽音樂）** | 低 | 中 | 需先解鎖音樂時間、長期佔用音訊焦點且報酬極低 |
| **Games / Offers / Surveys / Charge** | 不適合 | — | 需遊玩、填問卷或插電長時掛機，不符合守衛一次跑完的模式 |

### 2. 實作風險與注意事項

1. **首頁餘額精度不足**：主畫面上方只顯示縮寫（如 `5.2K`），單次 +1–2 點完全無法從首頁餘額變化驗證入帳，無法直接沿用現有的 `balancePattern` 確認機制，必須仰賴獎勵彈窗或進入 `Wallet` 頁面核對。
2. **啟動流程干擾多**：實測啟動後會先跳 `GET 50 FREE POINTS` 彈窗，關閉後緊接強制全螢幕插頁廣告，需額外處理開屏清理。
3. **提現風控風險**：Mode Earn 在 PayPal 提現時有較嚴格的異常行為審核，頻繁固定節奏自動看廣告容易觸發風控或鎖帳。
4. **背景元件衝突留意**：套件本身宣告了 `AppAccessibilityService` 與 `LockScreenReceiver`，雖預設未啟用，但並存時仍須避免焦點搶占。

---

## 五、建議方案

- **方案 A（推薦）**：不加入獎勵守衛，直接兌換現有可領金額，把手機時間與電量保留給收益更高的 App。
- **方案 B（極簡手動版）**：若仍希望自動化補齊至下一個兌換門檻，僅實作：
  1. 啟動 App → 關閉開屏彈窗與插頁廣告（自動領取 Daily Check-in）。
  2. 看固定上限的 Rewarded Video（例如每次上限 5–10 支）。
  3. 設定 `includeInAll = false`，僅在手動勾選時執行，不做 News / Music / Offers / Surveys。
