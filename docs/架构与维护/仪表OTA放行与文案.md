# 仪表 OTA 放行、文案与设置口径

长期有效的维护说明：仪表 OTA（手机 OTA 与离线整包刷写）的车型放行表、界面文案口径、刷写行为与对应回归入口。
**最后按实现核对：2026-12-14**（源码层与离线契约；未做真实仪表刷写）。

## 代码分层

| 位置 | 职责 |
| --- | --- |
| `webnext/.../MeterOtaPolicy.kt` | 纯策略：放行表、`modelAllowed` / `available` / `ae5iOnly`；型号归一化复用 `meterVehicleModel`，不依赖 Compose 与 Android |
| `webnext/.../CouiAe5iMeterControls.kt` | 页面判据薄封装：`meterOtaVehicle` = OTA 放行，`ae5iMeterVehicle` = AE5i 专属仪表控制（显示与自定义按键） |
| `composeApp/.../AndroidDeviceOtaPages.kt` 与 `webnext/.../AndroidDeviceHostPort.kt` | Android 0.21 共享页面和原生会话，负责确认、选包、路由校验、传输与结果展示 |
| `webnext/.../MeterPackPusher.java` | 离线整包发送与响应观察。手机 OTA 另走 `MeterOtaWire` |
| `webnext/.../CouiMeterOtaPage.kt` | 旧版 Android OTA 推送页，复用同一离线发送实现 |
| `webnext/.../CouiFirmwareCheckPage.kt` | 固件入口页：只检查更新；顶栏「本机 OTA 推送」（fwc_advanced）仍作为 `ota_push` 入口保留，不再有设置页 |
| `webnext/.../CouiDashboard.kt` | 路由 `ota`（检查更新）与 `ota_push`（本页）；`ota_settings` 已删除 |
| `webnext/src/main/res/values{,-en}/strings_coui_meter_ota.xml` | 本页全部文案（中英键集必须一致） |
| `webnext/src/main/res/values{,-en}/strings_coui_firmware_check.xml` | 固件检查页文案 |

## 车型放行（2026-12-09 起）

- 型号取自官方 `vehicleType`：同 VIN 时优先 `vehicle_home`，否则用 `CouiVehicle.raw`；由 `CouiAe5iMeterControls.meterVehicleModel` 去掉全部空白并转大写后**精确匹配**，不按前缀猜系列。
- 放行（手机 OTA 与离线整包刷写共用同一判断）：
  - `AE5I`；
  - AE4 非黑白屏（TFT）配置：`AE4PROMY25`、`AE4MAXMY25`、`AE4PRO2`、`AE4PRO2+`、`AE4MAX2`、`AE4MAX2+`、`AE4SE+升级版`、`AE4IPRO+`。
- 保持不放行：`AE4`/`AE4旧款`、`AE4MY25`、`AE4SE+旧款`（LCD 黑白屏）以及其它非 AE5i 车型；AE3 系列有自己的仪表包页面（`CouiAe3MeterPackagePage`），不在本页放行表内；演示车辆与共享车辆一律不放行。
- AE5i 专属的仪表显示与自定义按键控制**不随本次放开**，仍只对 `AE5I` 生效。
- 依据 2026-11-12 官方屏幕资料表（机型 → TFT/LCD）。新增同平台配置时，在 `MeterOtaPolicy.OTA_MODELS` 追加一条精确型号，并同步扩展 `test/MeterOtaPolicyContract.kt` 的用例。

## 文案口径（2026-12-09）

- 危险功能横幅只写**方法与注意事项**：进入仪表升级模式（先按住 DOWN，再按住 SET/Enter 约 10 秒，直到屏幕显示 OTA Update；反序进入 BT960）、连接方式、电量/充电/Ready 条件、不可逆、包来源。
- 不再出现：限定机型平台（Gemini）、具体固件版本（SW.x.xx.xx）、离线升级端口号（10086/10950）与「仅支持 xxx 平台」一类表述。
- 按钮文案：离线整包刷写显示「离线整包刷写（默认使用这个）」；手机 OTA 显示「手机 OTA（原厂包）」。
- 固件检查页只保留一句「检查当前车辆的仪表固件是否有可用更新。」，不再复述离线升级步骤与端口等待。

## Android 手动连接 Wi-Fi（共享 OTA 页）

- 系统 WLAN 已连接时无需再扫 Wi-Fi Direct。`AndroidDeviceHostPort` 在 `ota_push` 和兼容入口 `ota_settings` 显示本机和目标 IPv4；已有直连组优先。系统隐藏 SSID 时不主动申请权限。
- 仅 OTA 页可把未通过互联网验证的非标准热点列为候选。优先使用同子网唯一的 DHCP 或网关；两者都缺失时只提供子网第一个主机地址作为候选。地址冲突、VPN 或路由有歧义时不尝试连接。不按 `CF` 字样放行，不扫描网段或端口。
- 用户确认热点归属后可单独点击「读取仪表版本」。非标准热点必须先读到有效的手机 OTA 版本回执，确认刷写后还会在同一路由上复核版本。切换网络、退后台或切换账号/车辆后要重读；仅支持离线接收且不响应版本查询的旧固件不在此路径放行。版本回执不证明硬件型号或固件兼容性。

## 刷写行为

- 固定「传完触发刷写」：`push()` 的 `flash` 为 `true`；`MeterPushSettings`（`coui_meter_push` 偏好）与「仅推包 / 传完刷写」开关、其设置页、顶栏齿轮入口、`ota_settings` 路由全部删除。
- 仍然保留一次不可逆确认框（`cmota_confirm_flash`），点按钮先确认再传输；这是对刷写的唯一人工确认，不要因为「默认刷写」而删除。
- Android 离线整包在用户确认后保持屏幕常亮，结束时恢复原设置。锁屏或切后台仍会取消操作，切换账号、车辆或网络也会使原确认失效。
- `body done` 仅表示手机写完包体。保留 3 秒等待，随后复核会话和路由，在同一连接上发送一次 `OTA`。只有指令写出并刷新后才记录 `→ OTA` 并报告 100%。旧版 0.21 曾在写完包体时提前报告 100%。
- 指令发出后最多观察 15 秒。记录收到数据、无响应或连接中断，均不能证明已经刷写或重启。该通道没有已核实的安装确认格式，也不另外发重启指令。状态不明时保持供电，先核对仪表提示和版本，禁止自动重发。
- Android 共享页面的运行日志有相对毫秒数，自动显示最新一行，点「复制日志」可以复制最近 200 条。另可在应用日志中搜索「仪表固件推送」或 `source:meter-pack-push`，按运行号区分不同推送。仅记录阶段、连接方式、耗时、字节数和有限错误类型，进度和中间重试仅在页面显示。不会保存响应原文、固件内容或 Wi-Fi 名称。
- `trigger write begin` 表示准备写指令，`→ OTA` 表示本地写出并刷新。若出现 `stage=pre_trigger_check`，说明在发指令前的检查中断。若停在 `stage=trigger`，无法确定仪表是否接收，勿直接重推。
- 排查时取同一次页面推送日志的 `body done`、`drain`、`→ OTA` 和后续几行。开头的 `+OTA` 仅表示计划刷写。遇到 `no reply (normal)` 说明旧版没有读到数据，不能当作成功回执。

## 整包尺寸判定（2026-12-10 起）

- AE4 与 AE5 是同一平台、逻辑一致，不同版本或不同人编译出的整包字节数会有差异，**不再按唯一字节数放行**。
- `MeterPackVerify.MIN_PACK_BYTES = 80 MiB`：低于此值视为截断、拼接或半包，直接拒绝。
- `KNOWN_PACK_PROFILES` 改为**互不重叠的区间**：`80 MiB–135 MiB` 覆盖 AE4/AE5 平台整包，`135 MiB+1–143 MiB` 覆盖 AE7 较大档；命中任一区间即通过尺寸判定，真正的完整性由分区表 / 脚本 / payload 结构检查判定。
- 手机 OTA 与离线整包刷写都只调用 `profileForSize(...) != null`，型号判断走 `MeterOtaPolicy`；AE3 走自己的 `Ae3MeterPackage` 校验，不含 80 MiB 下界。
- 超出全部区间时错误信息会区分「低于下界（截断/拼接）」与「高于上界（别的平台或未确认的新版本）」。

## 已知边界

- 区间上界（135 / 143 MiB）目前是按两份实测包外推的保守值；出现更大或更小的合法整包时按上面的注释补区间，不要恢复成唯一字节数比较。
- 真实仪表刷写、AE4 实车 OTA 均未验证；本页改动只按源码与离线契约核对。

## 回归入口

```bash
# 车型放行策略 + 文案与「仅推包」移除的源码约定
node test/coui-meter-ota-policy-contract.mjs
# 整包尺寸区间（合成字节数，不需要真实整包）
node test/coui-meter-pack-profile-contract.mjs
# OTA 页接线、路由、包校验与协议边界
node test/coui-detail-presentation-contract.mjs
# 手机 OTA 本地 TCP 日志边界（固定元数据，不落包内容）
node test/coui-network-log-contract.mjs
```

Linux 上运行上述契约需要 `JAVA_HOME` 指向 JDK 21、`GRADLE_USER_HOME` 指向含 Gson/Kotlin 缓存的目录、`NATIVE_ANDROID_JAR` 指向 `android-37.0/android.jar`，并设置 `LANG=C.UTF-8`（否则含中文文件名的用例会因 `InvalidPathException` 失败）。Windows 本机按 `AGENTS.md` 的默认路径即可。
