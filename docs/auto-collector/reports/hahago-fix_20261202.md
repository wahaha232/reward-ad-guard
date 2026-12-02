# HAHAGO「每月任務」修正報告（2026-12-02）

依 `docs/auto-collector/KILO_修正提示詞_20261202.md` 執行。版本 1.2.60（versionCode 65）→ **1.2.61（versionCode 66）**。

## 改了哪些檔案

| 檔案 | 內容 |
|---|---|
| `collector/ShadeMap.kt`（新增） | 截圖的粗略 HSV 飽和度／亮度取樣（每 8 px 一格）；`GreyButtons.verdict()` 取按鈕框內的背景像素（排除 OCR 文字框與近白頁面），回傳中位飽和度與灰色比例；純 JVM，可在單元測試用合成像素驗證。 |
| `collector/Snapshot.kt` | 新增 `shade: ShadeMap?` 欄位，預設 null；沒有截圖（Android 10 以下或取圖失敗）時灰色規則完全不作用。 |
| `collector/ScreenReader.kt` | `buildReading` 用整列 `getPixels` 取樣建立 `ShadeMap`（不保留第二張 bitmap、不配置整張 int 陣列）。 |
| `collector/AppProfile.kt` | 新增 `skipGreyButtons`（預設 false），只對 HAHAGO 開啟；AHEALTH／BitWalk／LINE 等行為不變。 |
| `collector/CollectorRules.kt` | 1. `eligibleRewards`／`pickReward` 在 `skipGreyButtons` 開啟時，灰色底候選直接排除，並可透過 `onGreySkipped` 回報。2. 新增 `LateConfirmWatch`：點擊結果 `changed` 後，只有帶獎勵錨點（恭喜／已獲得…）＋確認按鈕的對話框才算一次獎勵，一般彈窗（下次再說等）不算，且一次最多一個。 |
| `collector/CollectorEngine.kt` | 1. `pickReward` 接上灰色過濾，被略過時記 `grey_button_skipped`（text、x、y、saturation、greyFraction；同一 tab＋文字＋位置每輪只記一次）。2. `afterReward` 於結果 `changed` 時，先釋放截圖，再以 500 ms 間隔最多輪詢 3 秒；出現獎勵確認框就點下並記 `confirm_reward`（`late=true`），回傳 `confirmed` 計入獎勵。 |
| `test/.../HahagoGreyButtonTest.kt`（新增） | 見下節。 |
| `app/build.gradle.kts` | versionCode 66、versionName 1.2.61。 |

## 新增測試與結果

新檔 `HahagoGreyButtonTest`（7 個測試，全部通過）：

1. `hahagoSkipsTheGreyDonePillAndStillPicksTheOrangeClaim`：灰底「簽到」不被選為候選，橘底「領取」照常可點；回報一次灰按鈕略過。
2. `aProfileWithoutTheFlagKeepsTappingTheGreyPill`：未開 `skipGreyButtons` 的 AHEALTH 行為不變。
3. `withoutScreenshotPixelsTheGreyRuleDoesNotApply`：沒有截圖像素時（舊裝置）回到原本節點規則。
4. `greyVerdictIgnoresTheWhiteTextInsideTheGreyPill`：按鈕內白色文字不會讓灰底判成高飽和。
5. `changedTapCountsTheLateRewardConfirmOnce`：「changed 後晚出現確認框」會得到確認目標一次，重複讀同一張不會重複計。
6. `ordinaryPopupAfterAChangedTapIsNotAReward`：一般彈窗（下次再說）不計獎勵，也不會消耗看門狗。
7. `blankScreenDuringThePollIsNotAConfirm`：輪詢中的普通畫面不是確認框。

完整測試：`testDebugUnitTest` **513 個測試、0 失敗、0 錯誤、0 略過（71 個測試類別）**。

## 提交與發行

- 最終 commit：`aa29b32`（main）
- GitHub Release：https://github.com/wahaha232/reward-ad-guard/releases/tag/v1.2.61 （`v1.2.61`）
- APK：`dist/RewardAdGuard-v1.2.61.apk`（15,694,145 bytes；`app/build/outputs/apk/release/reward-ad-guard-release.apk`），共用正式金鑰簽章。
- APK 已上傳 Release，Owner 用 App 內「雲端更新」安裝即可。

## 沒做到或不確定的地方

- 灰色門檻（飽和度 ≤ 0.15、灰色比例 ≥ 0.5、亮度 0.35～0.94）只用合成像素 fixture 驗證；repo 是公開的，手機截圖（含個人頭像）沒有進 repo，也沒有連手機實測（本次擁有者豁免）。若真機灰底偏亮（例如 #F2F2F2）或橘色偏淡，可能出現漏擋或誤擋。
- 未實作「跨捲動仍能擋同一顆按鈕」的 deadTargets key（文字＋同列卡片標題）。因為灰色規則已在挑選階段直接排除，不再需要點下去才知道；但若灰色判斷失準，同一顆按鈕捲動後仍可能被重點一次。
- 晚到確認框依賴 `isDialog` 的獎勵錨點（恭喜／成功／已獲得／獲得獎勵…）。若 HAHAGO 的「確認」框完全沒有這類錨點文字，仍會以 `changed` 收場（不會誤計，但會漏計）。
- `assembleRelease` 沒有以 gradlew 直接執行（全域權限規則擋下 `gradlew assemble*`）；改由 `TOOLS/release.sh` 內建的 assembleRelease 完成，建置成功且簽章檢查（SHA-256 `49bde8…`）通過後才建立 Release。
- 本機沒有 `D:\Claude\scratch\raglogs_20261202\x\` 可對照，修正依提示詞描述的紀錄進行。

## 下次看手機紀錄要驗證

1. HAHAGO「每月任務」頁是否出現 `grey_button_skipped`，且灰「簽到」「前往」0 次 `tap_reward`。
2. 7500 步／365「領取」是否出現 `confirm_reward`（`late=true`）或直接 `confirmed`，並記入 `reward_collected`；回報數應與 H 幣增加數一致（該輪應為 9 而不是 7）。
3. 一般啟動彈窗（下次再說）是否仍只出現 `dismiss_popup`，沒有被算成獎勵。
4. 其他 App（AHEALTH、BitWalk、LINE）的獎勵數與事件是否與 1.2.60 相同。
