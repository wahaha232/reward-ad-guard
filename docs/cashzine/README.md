# CASHZINE 獎勵收取（守衛支線專案）

把 Cashzine（`com.sky.sea.cashzine`）的每日獎勵納入「獎勵廣告守衛」自動收取，內建 profile 排在收取清單第一位。

- 2026-11-18 建立（原本是獨立資料夾 `D:\Claude\CASHZINE`）
- 2026-12-17 整合進守衛 repo，成為支線專案；文件都放在這個資料夾

## 程式在哪裡

CASHZINE 沒有獨立的程式，全部寫在守衛裡：

| 檔案 | 內容 |
|---|---|
| `app/src/main/java/com/rewardadguard/app/collector/CashzineRules.kt` | CASHZINE 畫面判斷（分頁、按鈕、彈窗、階梯、額外卡） |
| `app/src/main/java/com/rewardadguard/app/collector/CollectorEngine.kt` | 收取流程（`cz*` 開頭的函式、`cashzineMode`） |
| `app/src/main/java/com/rewardadguard/app/collector/AppProfile.kt` | 內建 profile `CASHZINE` |
| `app/src/test/java/com/rewardadguard/app/collector/Cashzine*Test.kt` | 單元測試 |
| `TOOLS/pc_test/` | 電腦端測試工具（`cz_test.cmd`，跑一輪並產生 REPORT.txt） |
| `docs/auto-collector/kilo-local-cz/` | 交給 Kilo 本地模型的 CASHZINE 工作單（S1～S7） |

## 收取步驟（依序）

簽到 → +60 看影片 → 轉盤 → 首頁金幣 → +60（再一次）→ 閱讀階梯 → 短劇階梯 → 額外卡 +600 → 回頭補做一輪

## 文件

| 文件 | 內容 |
|---|---|
| [CASHZINE_獎勵規則_20261203.md](CASHZINE_獎勵規則_20261203.md) | **官方／實測獎勵規則**，分析紀錄時逐項比對 |
| [獎勵總整理_20261118.md](獎勵總整理_20261118.md) | 可獲取獎勵總整理 |
| [實測紀錄_金幣加倍_20261118.md](實測紀錄_金幣加倍_20261118.md) | 11-18 實機操作紀錄 |
| [開發規劃_CASHZINE獎勵收取_20261123.md](開發規劃_CASHZINE獎勵收取_20261123.md) | 開發規劃（形式、規格、順序） |
| [實測指引_v1.2.38_20261123.md](實測指引_v1.2.38_20261123.md) | v1.2.38 實測指引 |
| [紀錄分析_20261203.md](紀錄分析_20261203.md)、[紀錄分析_20261204.md](紀錄分析_20261204.md) | 收取紀錄分析 |
| [近七天執行狀況_20261216.md](近七天執行狀況_20261216.md) | 12-10～12-16 執行狀況（InMobi 卡住、Play 商店搶前景，1.2.90 修正） |
| KILO本地模型_*.md | 交給 Kilo 本地模型的提示詞 |

## 收取紀錄怎麼看

手機上的紀錄在 `/sdcard/Android/data/com.rewardadguard.app/files/collector_runs/run_<日期_時間>/`（`summary.json`、`events.jsonl`、`shots/`），手機只保留最近幾天。

```
MSYS_NO_PATHCONV=1 adb pull /sdcard/Android/data/com.rewardadguard.app/files/collector_runs <本機資料夾>
```

`events.jsonl` 裡 CASHZINE 的事件都以 `cz_` 開頭；每步開始是 `cz_step`，回頭補做是 `cz_recheck_step`。

## 進度

- 2026-11-23 守衛 v1.2.38 起內建 CASHZINE（簽到、+60、轉盤、首頁金幣＋加倍）
- 2026-12-03～12-11 閱讀／短劇階梯、額外卡 +600、回頭補做、Tapjoy 彈窗
- 2026-12-16 v1.2.90：InMobi「Skip to Google Play」結尾卡上的 Play 安裝卡片另外關閉、Play 商店蓋住 App 時改按返回／重開；**待實機驗證**（看 `ad_play_sheet_dismiss`、`recover_store_back`、`recover_store_fresh` 事件）
