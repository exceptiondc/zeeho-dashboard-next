# iOS 发布流程

iOS 安装包是**未签名 IPA**，使用者需自签安装。安装包本身作为构建存档放在本仓库 GitHub Releases；
应用内「我的 → 检查更新」的数据源按通道区分：

| 通道 | 工作流 | tag | 应用内更新源 |
| --- | --- | --- | --- |
| 测试版 `prerelease` | `iOS IPA · CI prerelease`（push main 自动） | `ios-prerelease-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | GitHub Releases API（`CiReleasePolicy`） |
| 正式版 `release` | `iOS IPA · Release`（手动 `workflow_dispatch`） | `ios-release-v<版本>-build<构建号>-<短SHA>-<runId>-<attempt>` | 产物仓库 `zeeho-3d-models` 的 `app/version2.json` |

两个通道都**不强制升号、随时可构建**；构建成功即把 IPA 存入 GitHub Release 存档（预发布不设数量上限）。
预发布只代表编译与静态契约通过，未经真机验证，不得写入产物仓库。

## 版本号

Android 与 iOS **共用** `app-shell/gradle.properties` 的 `webnext.versionName` / `webnext.versionCode`，
统一由 `node tools/version.mjs plan|bump patch|minor|major` 规划，高水位来自产物仓库清单
（`app/version3.json`、`app/version2.json` 中本应用条目）与本机 `.state/` 检查点。

> **强制**：把 IPA 推进产物仓库前必须升号。客户端按构建号判新，同号覆盖会让用户收不到更新。

## 正式版清单：`app/version2.json`

该文件是 AltStore 风格的源文件（顶部是源信息，`apps[]` 是应用列表），几何面板 iOS 的条目为：

```json
{
  "name": "Zeeho Panel",
  "bundleIdentifier": "io.github.lswlc33.zeehocoui.ios",
  "version": "0.22.0",
  "buildVersion": "65",
  "versionDate": "2026-12-14T00:00:00Z",
  "localizedDescription": "每行一句的更新说明",
  "downloadURL": "https://<CF 源域名>/app/zeehocoui-ios.ipa?sha256=<64 位十六进制>",
  "size": 12345678,
  "versions": [
    {"version": "0.22.0", "buildVersion": "65", "date": "2026-12-14T00:00:00Z",
     "localizedDescription": "…", "downloadURL": "…", "size": 12345678, "minOSVersion": "15.0"}
  ]
}
```

- 更新日志写在 `localizedDescription`，来源是本仓库 `ios-shell/release-notes-ios.txt`。
- `downloadURL` 默认使用 CF 源域名并带 `?sha256=` 摘要；旧面板条目（`io.github.lswlc33.dashboard.ios`）
  与 `app/version.json`、`app/zeehowebnext.apk` 不得改动。

## 发布步骤

1. 升号：`node tools/version.mjs plan patch|minor|major` 确认后 `bump`（一次发布集只占一个号）。
2. 写更新说明：`ios-shell/release-notes-ios.txt`，每行一句动宾句。
3. 提交推送，手动触发 `iOS IPA · Release`，等待 GitHub Release 出现 `ios-release-…` 与 IPA 资产。
4. 下载 `ZeehoDashboard-iOS-v<版本>-build<构建号>-<短SHA>.ipa`，在仓库根执行：
   `node tools/stage-ios-release.mjs <ipa> ../zeeho-3d-models`（只校验并原子写入，不签名、不推送）。
5. 在产物仓库核对 `app/zeehocoui-ios.ipa`、`app/version2.json` 与本应用条目，然后提交推送。
6. 线上核对：清单可访问、`downloadURL` 可下载、`sha256` 与字节一致、版本号大于已发布记录。

CI 正式版成功 **不等于** 已发布；没做完第 5、6 步就还是内部存档。

## 现状差异（未完成项）

`StableReleasePolicy` 与 `tools/stage-ios-release.mjs` 目前指向自定义的 `app/version-ios.json`（`schema=1`），
与本流程的 `app/version2.json` 不一致。迁移完成前：

- 正式版客户端无法从 `version2.json` 读到更新（现有实现只认 `version-ios.json`）；
- 发布者按本流程只在产物仓库写 `version2.json`，不要同时维护两份清单。

## 验证

```bash
node test/coui-ci-update-ios.mjs      # 通道、注入键与策略契约
node test/version-contract.mjs        # 版本号工具与清单过滤
node tools/version.mjs plan patch     # 只读规划，不改文件
node ios-shell/Tests/native-port-contract.mjs
```

上述均为离线/静态检查；Swift 编译、签名与真机行为需要 macOS + Xcode 或实际设备，不得据此声称已验收。
