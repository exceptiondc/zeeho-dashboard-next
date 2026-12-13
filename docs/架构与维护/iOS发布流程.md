# iOS 发布流程

iOS 安装包本身走**本仓库的 GitHub Releases**（未签名 IPA，需使用者自签安装），但两条更新通道的数据源不同：
正式版以**产物仓库** `zeeho-3d-models` 的 `app/version-ios.json` 为准，测试版才读 GitHub Releases。

## 两条通道

| 通道 | 工作流 | tag 形态 | GitHub 标记 | 应用内更新源 |
| --- | --- | --- | --- | --- |
| 测试版 `prerelease` | `iOS IPA · CI prerelease`（push main 自动） | `ios-prerelease-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | Pre-release | GitHub Releases API（`CiReleasePolicy`） |
| 正式版 `release` | `iOS IPA · Release`（`workflow_dispatch`） | `ios-release-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | 普通 Release | 产物仓库 `app/version-ios.json`（`StableReleasePolicy`） |

版本号与构建号来自 `app-shell/gradle.properties` 的 `webnext.versionName` / `webnext.versionCode`，
CI 打包时注入 `ZeehoUpdateChannel` / `ZeehoCiVersionName` / `ZeehoCiVersionCode` 等键；未升号时同一版本的
新构建仍靠 `runId` / `runAttempt` 判新（仅测试通道）。

## 正式通道清单

产物仓库的 `app/version-ios.json`（`schema=1`，另附 `app/zeehocoui-ios.ipa`）：

```json
{
  "schema": 1,
  "platform": "ios",
  "channel": "release",
  "packageName": "io.github.lswlc33.zeehocoui.ios",
  "versionName": "0.22.0",
  "versionCode": 65,
  "url": "https://lswlc33.github.io/zeeho-3d-models/app/zeehocoui-ios.ipa",
  "sha256": "<64 位十六进制>",
  "size": 12345678,
  "notes": "每行一句的更新说明",
  "releasedAt": "2026-12-14T00:00:00Z"
}
```

客户端 `StableReleasePolicy` 的判定：

- `schema`、`platform`、`channel`、`packageName` 必须完全匹配，否则整条作废（不算“已是最新”）。
- `url` 必须是 https、443 端口、允许的产物仓库主机、以 `.ipa` 结尾，且不带查询串或片段。
- `sha256` 与 `size` 必填；版本号必须严格大于已安装构建号才提示更新。
- 清单依次从 raw.githubusercontent、GitHub Pages、jsDelivr 读取；任一镜像通过校验即采用。

## 发布正式版

1. 升号：`node tools/android-version.mjs plan|bump minor|patch --published ../zeeho-3d-models/app/version3.json`。
   iOS 正式版同样使用这套版本号，**不升号的老版本用户收不到更新**。
2. 更新 `ios-shell/release-notes-ios.txt`（每行一句、不超过 40 字），提交推送。
3. 手动触发 `iOS IPA · Release`（`publish_release: true`），CI 构建并发布 GitHub Release。
4. 下载产出的 `ZeehoDashboard-iOS-v<版本>-build<构建号>-<短SHA>.ipa`，在本机执行：

   ```bash
   node tools/stage-ios-release.mjs <ipa> ../zeeho-3d-models
   ```

   脚本只做校验与原子写入（包名、`ZeehoUpdateChannel=release`、版本、说明、SHA-256、大小、禁止降级），
   不签名、不推送。
5. 核对 `app/version-ios.json` 与 `app/zeehocoui-ios.ipa`，再由发布者 `git add/commit/push` 产物仓库。
6. 客户端「我的 → 检查更新」在正式版上读该清单，显示新版本与更新日志，按钮打开 IPA 下载地址；未签名包仍需自签安装。

> CI 只负责构建与发布 GitHub Release；产物仓库的写入由发布者在本地完成，避免 CI 持有产物仓库凭据。

## 构建期注入与测试通道

`tools/ci-build-ios.sh` 在 `GITHUB_ACTIONS=true` 且 `RELEASE_CHANNEL` 为 `prerelease` 或 `release` 时，把
`ZeehoUpdateChannel`、`ZeehoCiRunId`、`ZeehoCiRunAttempt`、`ZeehoCiCommit`、`ZeehoCiVersionCode`、
`ZeehoCiVersionName` 注入 App 的 `Info.plist`（本地构建保持仓库 plist 不变）；release 说明正文同时写入
`Platform / Channel / Version / Build / Commit / Artifact / SHA-256 / Workflow` 元数据行，测试通道客户端逐项校验。

测试通道的 `CiReleasePolicy`：tag 通道必须与 GitHub `prerelease` 标记、说明里的 `Channel` 行三者一致；
`release` 安装只接受正式版，`prerelease` 安装可被提升到正式版（但正式版安装不再读 GitHub）。

## 验证

```bash
node test/coui-ios-stable-update.mjs    # 正式通道数据源、清单校验、发布脚本与双语资源
node test/coui-ci-update-ios.mjs        # 测试通道注入键、通道与策略契约
node ios-shell/Tests/native-port-contract.mjs
bash tools/ci-preflight-ios.sh          # macOS 上额外做批量 swiftc -parse 与 plist 校验
```

Kotlin 侧由 `CiReleasePolicyTest` 与 `StableReleasePolicyTest`（commonTest）覆盖；Kotlin 单测需在 Gradle 环境执行，
本仓库 iOS 工作流只做编译与打包。未签名 IPA 的签名与真机行为不属于 CI 验证范围。
