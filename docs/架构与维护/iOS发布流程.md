# iOS 发布流程

iOS 安装包通过**本仓库的 GitHub Releases** 分发（未签名 IPA，需使用者自签安装），与 Android 的产物仓库
（`zeeho-3d-models` 的 `app/zhbnext.apk` + `app/version3.json`）是两条独立通道。应用内「我的 → 检查更新」
读取 `CiReleasePolicy.API_URL` 列出的 releases，按**通道**筛选，因此发布时选错通道会导致用户收不到更新。

## 两条通道

| 通道 | 工作流 | tag 形态 | GitHub 标记 | 用途 |
| --- | --- | --- | --- | --- |
| 测试版 `prerelease` | `iOS IPA · CI prerelease`（push main 自动） | `ios-prerelease-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | Pre-release | 日常构建、回归 |
| 正式版 `release` | `iOS IPA · Release`（`workflow_dispatch`） | `ios-release-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | 普通 Release | 对外正式版 |

版本号与构建号来自 `app-shell/gradle.properties` 的 `webnext.versionName` / `webnext.versionCode`；
未升号时同一版本的新构建仍靠 `runId` / `runAttempt` 判新。

## 构建期注入

`tools/ci-build-ios.sh` 在 `GITHUB_ACTIONS=true` 且 `RELEASE_CHANNEL` 为 `prerelease` 或 `release` 时，把
`ZeehoUpdateChannel`、`ZeehoCiRunId`、`ZeehoCiRunAttempt`、`ZeehoCiCommit`、`ZeehoCiVersionCode`、
`ZeehoCiVersionName` 注入 App 的 `Info.plist`（本地构建保持仓库 plist 不变）。release 说明正文同时写入
`Platform / Channel / Version / Build / Commit / Artifact / SHA-256 / Workflow` 元数据行，客户端逐项校验。

## 客户端的更新判定

`CiReleasePolicy`（commonMain）：

- tag 中的通道必须与 GitHub 的 `prerelease` 标记、说明里的 `Channel` 行三者一致，否则整条跳过。
- 已安装版本来自 `ZeehoUpdateChannel`：
  - `release` 安装只接受 `*-release-*`，不会退回测试通道；
  - `prerelease` 安装同时接受两条通道，因此可以被提升到正式版；
  - 版本号相同则比较 `runId`、再比较 `runAttempt`。
- 资产名、下载地址、页面地址、`SHA-256` 与大小都必须与 tag/说明自洽，否则跳过而不是报“已是最新”。

> 迁移注意：旧版本客户端只识别 `prerelease` tag。让老用户走到正式版，需要先发一次 `prerelease` 构建
> （旧客户端可见），用户安装后再发 `release` 正式版。

## 验证

```bash
node test/coui-ci-update-ios.mjs        # 注入键、通道、策略与绑定的源码契约
node ios-shell/Tests/native-port-contract.mjs
bash tools/ci-preflight-ios.sh          # macOS 上额外做批量 swiftc -parse 与 plist 校验
```

Kotlin 侧的通道选择由 `CiReleasePolicyTest`（commonTest）覆盖：稳定通道只收正式版、测试安装可被提升、
tag/标记/说明三处不一致时拒绝。Kotlin 单测需在本机或 CI 的 Gradle 环境执行；本仓库 iOS 工作流只做编译与打包。

## 发布后核对

1. Release 页面存在对应 tag，资产为 `ZeehoDashboard-iOS-v<版本>-build<构建号>-<短SHA>.ipa`。
2. Release 正文含全部元数据行，`Channel` 与 tag 通道一致。
3. 客户端「检查更新」能选中该构建（版本号更大，或同版本但 runId 更大）。
4. 未签名 IPA 需自签后才能安装；签名与真机行为不属于 CI 验证范围。
