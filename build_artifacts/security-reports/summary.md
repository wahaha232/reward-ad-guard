## 資安檢查結果

### ✅ 通過：沒有高風險項目

- gitleaks：0 筆
- Semgrep：{'WARNING': 3}
- OSV-Scanner：找不到 lockfile／套件清單檔，未檢查套件漏洞（Gradle 專案請改看 Dependabot）
- mobsfscan：81 筆

### 中風險（只列出，共 4 筆）
- [Semgrep WARNING] exported_activity app/src/debug/AndroidManifest.xml:53
- [Semgrep WARNING] exported_activity app/src/main/AndroidManifest.xml:83
- [Semgrep WARNING] exported_activity app/src/main/AndroidManifest.xml:101
- [mobsfscan WARNING] android_manifest_missing_explicit_allow_backup app/src/debug/AndroidManifest.xml:1

低風險／資訊類 80 筆，只計數，細節看報告檔。

詳細報告：本次執行的 Artifacts → security-reports