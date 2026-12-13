# iOS 发布流程

iOS 安装包是**未签名 IPA**，使用者需自签安装。安装包作为构建存档放在本仓库 GitHub Releases；
应用内「我的 → 检查更新」的数据源按通道区分：

| 通道 | 工作流 | tag | 应用内更新源 |
| --- | --- | --- | --- |
| 测试版 `prerelease` | `iOS IPA · CI prerelease`（push main 自动） | `ios-prerelease-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | 本仓库 GitHub Releases（`CiReleasePolicy`） |
| 正式版 `release` | `iOS IPA · Release`（手动 `workflow_dispatch`） | `ios-release-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | 产物仓库 `zeeho-3d-models` 的 `app/version2.json`（`StableReleasePolicy`） |

两条通道都**不强制升号、随时可构建**，构建成功即把 IPA 存入 GitHub Release 存档（预发布不设数量上限）。
预发布只代表编译与静态契约通过，未经真机验证，**不得写入产物仓库**。

## 版本号

Android 与 iOS **共用** `app-shell/gradle.properties` 的 `webnext.versionName` / `webnext.versionCode`，
统一由 `node tools/version.mjs plan|bump patch|minor|major` 规划；高水位来自产物仓库清单
（`app/version3.json`、`app/version2.json` 中本应用条目）与本机 `.state/` 检查点。

> **强制**：把 IPA 推进产物仓库前必须升号。客户端按构建号判新，同号覆盖会让用户收不到更新。

## 正式版清单：`app/version2.json`

该文件是 AltStore 风格的源文件（顶部是源信息，`apps[]` 是应用列表）。几何面板 iOS 的条目按
`bundleIdentifier` 定位，形如：

```json
{
  "name": "几何面板",
  "bundleIdentifier": "io.github.lswlc33.zeehocoui.ios",
  "subtitle": "极核电动车车况与骑行数据面板",
  "version": "0.22.0",
  "buildVersion": "65",
  "versionDate": "2026-12-14T00:00:00Z",
  "versionDescription": "每行一句的更新说明",
  "downloadURL": "https://zhb.xn--fiqz59cpva341l.top/app/zeehocoui-ios.ipa?sha256=<64 位十六进制>",
  "size": 12345678,
  "versions": [
    {"version": "0.22.0", "buildVersion": "65", "date": "…", "localizedDescription": "…",
     "downloadURL": "…", "size": 12345678, "minOSVersion": "15.0"}
  ]
}
```

- 条目级 `localizedDescription` 是应用介绍，**版本级 `localizedDescription`** 才是「这次更新了什么」；
  客户端优先显示版本级说明，缺失时回退 `versionDescription`。
- `downloadURL` 默认使用 CF 源域名并带 `?sha256=` 摘要；客户端只接受 https、443、允许主机、
  以 `.ipa` 结尾且查询串仅有 `sha256` 的地址。
- 旧面板条目（`io.github.lswlc33.dashboard.ios`）、`app/version.json`、`app/zeehowebnext.apk` 不得改动。

## 发布步骤

1. 升号：`node tools/version.mjs plan patch|minor|major` 确认后 `bump`（一次发布集只占一个号）。
2. 写更新说明：`ios-shell/release-notes-ios.txt`，每行一句、不超过 40 字、以句号结尾。
3. 提交推送，手动触发 `iOS IPA · Release`，等 GitHub Release 出现 `ios-release-…` 与 IPA 资产。
4. 下载 `ZeehoDashboard-iOS-v<版本>-build<构建号>-<短SHA>.ipa`，在仓库根执行：
   `node tools/stage-ios-release.mjs <ipa> ../zeeho-3d-models`
   （校验包名、`ZeehoUpdateChannel=release`、版本、说明、SHA-256、大小与禁止降级；只写文件，不签名、不推送）。
   可用 `IOS_DOWNLOAD_BASE` 覆盖下载前缀，默认 `https://zhb.xn--fiqz59cpva341l.top/app/`。
5. 在产物仓库核对 `app/zeehocoui-ios.ipa`、`app/version2.json` 的本应用条目（版本、大小、`?sha256=`），
   然后提交推送。
6. 线上核对：清单可访问（raw / Pages / jsDelivr 任一镜像）、`downloadURL` 可下载、`sha256` 与字节一致、
   构建号大于已发布记录。

CI 正式版成功 **不等于** 已发布；没做完第 5、6 步就还是内部存档。

## 验证

```bash
node test/coui-ios-stable-update.mjs   # 正式通道清单、移交工具与文案契约
node test/coui-ci-update-ios.mjs       # 测试通道与 CI 注入契约
node test/version-contract.mjs         # 版本号工具与清单过滤
node tools/version.mjs plan patch      # 只读规划，不改文件
node ios-shell/Tests/native-port-contract.mjs
```

以上均为离线/静态检查；Swift 编译、签名与真机行为需 macOS + Xcode 或实际设备，不得据此声称已验收。
