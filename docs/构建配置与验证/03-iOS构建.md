# iOS 构建

本文说明 iOS 宿主怎么编、共享 framework 从哪来、怎么打 unsigned IPA 以及产物怎么查。结论：**iOS 只能在 macOS + 完整 Xcode（26.2）下构建；本仓库产出未签名 IPA，装到设备需自行重签**。

## 工程与调用方式

- 工程：`ios-shell/ZeehoCouiApp.xcodeproj`，共享 scheme `ZeehoCouiApp`（同时构建宿主、`ZeehoCouiWidgets.appex` 与静态 `ZeehoSystemShared.framework`）。
- Bundle ID `io.github.lswlc33.zeehocoui.ios`，iOS 15.0+，arm64 真机与 arm64 模拟器（未配置 x86_64 模拟器）。
- 本机手工构建用宿主脚本，默认只编译、不安装、不签名：

```bash
bash ios-shell/scripts/build-ios.sh                                                   # Debug arm64 模拟器
bash ios-shell/scripts/build-ios.sh --configuration Release --sdk iphonesimulator
bash ios-shell/scripts/build-ios.sh --configuration Debug --sdk iphoneos                # 真机架构，未签名
bash ios-shell/scripts/build-ios.sh --destination 'platform=iOS Simulator,id=<UDID>' --derived-data <dir>
```

需要签名时在 Xcode 或被忽略的 `ios-shell/Configuration/Local.xcconfig` 配好自己的 Team，再显式传 `--signing configured`。Host 与 Widget 必须拿到相同的 App Group 与 Keychain access group 授权；脚本不会自动申请权限、注入证书或凭据。

## 共享 framework 与资源

Xcode 构建阶段在 Swift 编译前调用 `ios-shell/scripts/embed-framework.sh`，它保留 Xcode 原始环境并执行：

```text
:composeApp:embedAndSignAppleFrameworkForXcode
```

Kotlin 按 `CONFIGURATION` / `SDK_NAME` / `ARCHS` 选择 Debug/Release 与 device/simulator，输出静态 `ZeehoCoui.framework`，查找目录由 `ios-shell/Configuration/Base.xcconfig` 固定为 `app-shell/composeApp/build/xcode-frameworks/<CONFIGURATION>/<SDK_NAME>/ZeehoCoui.framework`。静态 framework 只链接，不加 Embed Frameworks 阶段。

Compose 1.11.1 的 iOS 资源同步会把资源复制到 `$BUILT_PRODUCTS_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/compose-resources`。不要关掉这个同步、也不要另写复制脚本；构建阶段与外层脚本都会检查资源目录，缺资源不会当成功。

只有 macOS 注册 iOS target；在 Linux/Windows 调 `iosSimulatorArm64` 等任务会明确报错，不生成替代产物。

## 打 IPA

```bash
bash tools/ci-build-ios.sh
```

脚本复用共享 scheme，只构建一次 Kotlin framework，再把实际 `.app` 放进 `Payload/` 打包成 IPA，并输出 `ipa_path`（CI 直接读这个输出）。它不 archive、不 export、不上传、不发布。

**unsigned IPA 不能直接安装**：需要有效证书、描述文件和正确的 App Group / Keychain entitlement 重签。这条通道不需要 Apple 证书或 App Store Connect 密钥，也不代表 App Store 可提交。

## 产物检查

```bash
python ios-shell/scripts/verify-products.py <产物目录>          # 只检查真实 Xcode 输出
python tools/ios-app-icons.py                                    # 图标只检查
python tools/ios-app-icons.py --generate                          # 需要 Pillow 时重新生成
```

`verify-products.py` 检查 arm64 Mach-O、嵌入的 `.appex`、扩展自己的非空 `Metadata.appintents/extract.actionsdata`、静态 Swift 模块、最低系统版本与签名配置；配置签名模式时还检查实际签名与共享组 entitlement。缺 macOS、完整 Xcode、SDK、JDK、Gradle wrapper 或产物一律非零失败，不伪造输出。

## 非 Apple 主机能做到什么

```bash
node test/coui-ios-source-contract.mjs
node ios-shell/Tests/native-port-contract.mjs
bash -n ios-shell/scripts/build-ios.sh ios-shell/scripts/embed-framework.sh tools/ci-build-ios.sh
```

这些只检查源码、资源引用与合成并发模型，**不能证明 Kotlin/Native 或 Swift 编译成功**。framework 链接、Mach-O、扩展 metadata、Compose 资源要真机编译；签名、安装、Keychain、WidgetKit、CarPlay 与真实账号/车辆要分别验收。

Apple 原生存储回归（Apple Silicon Mac + arm64 模拟器）：

```bash
cd app-shell && ./gradlew :composeApp:iosSimulatorArm64Test --console=plain
```

它检查 Keychain 查询字典的 CFBoolean 类型、合成 service/account 的增改读，以及受保护目录读写；会清理自己的 Keychain 条目，不碰正式账号快照。模拟器不覆盖真机锁屏与重签后的 Keychain 权限。

## 边界与坑

- 不要在 Linux 上把 `bash -n` 或源码契约当成"iOS 构建通过"。
- 改 `Info.plist`、`PrivacyInfo.xcprivacy` 或 entitlement 属于平台能力变更，需重新审计 required-reason API 与共享组声明；隐私清单存在不等于通过 Apple 审核。
- 版本号与 Android 共用 `app-shell/gradle.properties`，发布与清单更新见[05 发布流程](05-发布流程.md)。
