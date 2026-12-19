# 仪表与 OTA

本文说明仪表显示能力的版本门控、孪生仪表（功率圆环 / Boost / 测速）的数据来源，以及手机 OTA 与离线整包刷写的实现边界。结论：**仪表能力按固件版本做"数字比较"门控，OTA 按精确车型放行、按区间校验整包尺寸，刷写固定"传完触发"且只有一次不可逆确认**。

## 仪表显示能力与版本门控

| 能力 | 引入版本 | 判据 | 动作码 |
| --- | --- | --- | --- |
| 速度卡 | `WS.2.00` | `supportsCards` = `atLeast(v, 2, 0)` | `C`（张数）、`O`（不透明度） |
| 离线音效 | `WS.2.02` | `supportsAudio` = `atLeast(v, 2, 2)` | `audio/read`、`audio/<1–5>` |
| 自定义键 | `WS.2.03` | `supportsKey` = `atLeast(v, 2, 3)` | `ZHKEY1` + 动作码 0–3 |
| 解速/限速表显 | `WS.2.04` | `supportsSpeedGesture` = `atLeast(v, 2, 4)` | `ZHKEY1` + 动作码 4/5/6 |
| 旧版表显 | `WS.1.99` | `LEGACY_VERSION` 单独放行 | `ZHSPD1` 回执 |

- `MeterDisplayWire.parseVersion` 只接受完整 `WS.<数字>.<数字>`，其它一律返回 `null` 且**不抛异常**；`atLeast` 解析失败返回 `false`（无法识别即不支持）。
- 必须按数字比较：`WS.2.05` 及以后都继承 2.04 能力，等值匹配会让新固件丢掉自定义键与解速入口。次版本不要求补零（`WS.2.4` 等价 `WS.2.04`），主版本优先。
- 不接受 `null`、空串、`2.33`、`WS.2`、`WS.2.`、小写 `ws.2.33`、带空白或整段回执（`AE5I WS.2.33`）。
- 回执按**行**读（读到换行结束，有 `MAX_REPLY_LENGTH` 上限，读完仍要求连接结束），版本号用正则从回执里提取，不用固定下标截取——否则 `WS.2.100` 会被截断。原车按键回执不绑版本。

代码分层：

| 位置 | 职责 |
| --- | --- |
| `webnext/.../MeterDisplayWire.java` | 版本解析与能力判据唯一来源；表显/速度卡/自定义键/原车按键/音效/电池回执 |
| `webnext/.../AndroidDeviceHostPort.kt` | 主机侧读写，直接用 `supportsCards`/`supportsKey`，不重复判版本 |
| `webnext/.../CouiAe5iMeterControls.kt` | AE5i 仪表控制页：能力入口、动作码选项、音效 |
| `composeApp/.../ui/AndroidDeviceMeterControls.kt` | 共享页等价实现 `meterVersionAtLeast(v, major, minor)`，规则必须与 Java 侧一致 |
| `composeApp/.../ui/VehicleSettingsPage.kt` | 写 `142` 前按 `atLeast(version, 2, 4)` 决定是否先切回原车按键 |

新增版本相关能力：先登记引入版本，再改 `atLeast` 阈值，同步共享页等价实现与 `test/MeterDisplayWireContract.java`。

## 孪生仪表

功率圆环、全屏 Boost 与融合测速属于"孪生仪表"数据层，入口按车型与固件能力显示：

| 位置 | 职责 |
| --- | --- |
| `composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/AndroidDeviceGaugePages.kt` | 共享仪表页与设置页 |
| `composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/AndroidDeviceGaugePages.kt` + `composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/platform/DeviceHostPort.kt` | 仪表会话、生命周期与连接能力 |
| `composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/AndroidDeviceGaugePages.kt` + `AndroidDeviceGaugeBoost.kt` + `AndroidDeviceGaugeFormula.kt` | 仪表展示策略、Boost 与圆环公式 |
| `composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/AndroidDeviceGaugePages.kt` | GPS 测速与 IMU 融合页面接线 |

原则：观测缺失保持未知（不补 0），功率由同帧有效电压与电流派生，重启/切账号后重新建立证据；具体门控以 `CouiGaugePolicy`/机型判据为准，不从"页面能打开"推导实车可用。

## OTA：车型放行

`webnext/.../MeterOtaPolicy.kt` 是纯策略：型号取自官方 `vehicleType`（同 VIN 优先 `vehicle_home`，否则车辆行原始字段），去掉空白并转大写后**精确匹配**，不按前缀猜系列。

- 放行（手机 OTA 与离线整包共用同一判断）：`AE5I`；AE4 非黑白屏（TFT）配置 `AE4PROMY25`、`AE4MAXMY25`、`AE4PRO2`、`AE4PRO2+`、`AE4MAX2`、`AE4MAX2+`、`AE4SE+升级版`、`AE4IPRO+`。
- 不放行：`AE4`/`AE4旧款`、`AE4MY25`、`AE4SE+旧款`（LCD 黑白屏）与其它非 AE5i 车型；AE3 走自己的整包页（`Ae3MeterPackage.java`）；演示车辆与共享车辆一律不放行。
- AE5i 专属的仪表显示与自定义按键控制**不随 OTA 放行扩大**，仍只对 `AE5I` 生效。
- 新增同平台配置时在 `MeterOtaPolicy.OTA_MODELS` 追加精确型号，并扩展 `test/MeterOtaPolicyContract.kt` 用例。

## OTA：刷写行为

- 固定「传完触发刷写」（`flash=true`）：`MeterPushSettings` 偏好、"仅推包/传完刷写"开关、设置页、顶栏齿轮与 `ota_settings` 路由都已删除。
- 仍保留一次不可逆确认（`cmota_confirm_flash`）：点按钮先确认再传输，这是唯一人工确认，不要因为"默认刷写"而删。
- `body done` 只表示手机写完包体。连接建立后由后台读取线程持续接收仪表回包（`MeterPackPusher.Receiver`，对齐 ZEEWHO KeyOTA 的 `_KeyOtaSocketSession`）：大小帧与文件名帧后各等待 1 秒（大小恰好 6 位时补换行），正文按 128 KiB 分块写出。随后进行动态排空落盘：至少等待 3.5 秒，且连续 2 秒未再收到仪表回包（任意字节，含 ACK `82 86 96`）才允许发送 `OTA`；排空期间断线、读取异常，或持续回包超过 25 秒均中止，不发送 `OTA`。排空完成后复核会话与路由，在同一连接发一次 `OTA`。只有指令写出并刷新后才记录 `→ OTA` 并报 100%。
- 指令发出后最多观察 15 秒。收到数据、无响应、连接中断都不能证明已刷写或重启；该通道没有已核实的安装确认格式，也不另发重启指令。状态不明时保持供电，先核对仪表提示与版本，**禁止自动重发**。
- Android 共享页运行日志有相对毫秒数，自动显示最新一行，"复制日志"可复制最近 200 条；应用日志里搜「仪表固件推送」或 `source:meter-pack-push`，按运行号区分。只记录阶段、连接方式、耗时、字节数与有限错误类型，不保存响应原文、固件内容或 Wi-Fi 名称。
- `trigger write begin` = 准备写指令，`→ OTA` = 本地写出并刷新；停在 `stage=trigger` 时无法确定仪表是否接收，勿直接重推。停在 `stage=drain` 表示排空阶段断线、读异常或持续回包超过 25 秒而中止，未发送 `OTA`。排空日志形如 `drain complete; acks=…; received=…; waitedMs=…`。开头的 `+OTA` 只表示计划刷写；`no reply (normal)` 不是成功回执。

## OTA：整包与连接

- 整包尺寸不再按唯一字节数放行：`MeterPackVerify.MIN_PACK_BYTES = 80 MiB`（低于即截断/拼接/半包，直接拒绝），`KNOWN_PACK_PROFILES` 是互不重叠的区间——`80–135 MiB` 覆盖 AE4/AE5 平台，`135–143 MiB` 覆盖 AE7 较大档；命中任一区间即通过尺寸判定，完整性由分区表/脚本/payload 结构检查判定。
- 超出全部区间时错误信息区分"低于下界（截断）"与"高于上界（别的平台或未确认的新版本）"。上界目前是两份实测包外推的保守值，出现更大/更小的合法整包时补区间，不要恢复唯一字节数比较。
- 手机 OTA 走 `MeterOtaWire`（TCP 10950）；离线整包走 `MeterPackPusher.java`。Android 侧连接：系统 WLAN 已连接就不必再扫 Wi-Fi Direct；OTA 页可把未通过互联网验证的非标准热点列为候选，优先同子网唯一 DHCP/网关，两者都缺时只给子网第一个主机地址；地址冲突、VPN 或路由有歧义不尝试连接，不按 `CF` 字样放行、不扫网段与端口。
- 只有用户确认热点归属后才能单独点「读取仪表版本」；非标准热点必须先读到有效手机 OTA 版本回执，刷写后还要在同一路由复核版本。切网络、退后台或切换账号/车辆后重读。版本回执不证明硬件型号或固件兼容。

## 文案口径

危险功能横幅只写**方法与注意事项**：进入仪表升级模式（先按住 DOWN，再按住 SET/Enter 约 10 秒，直到屏幕显示 OTA Update；反序进入 BT960）、连接方式、电量/充电/Ready 条件、不可逆、包来源。不再出现限定机型平台、具体固件版本、离线升级端口号与"仅支持 xxx 平台"一类表述。按钮文案：离线整包刷写「离线整包刷写（默认使用这个）」，手机 OTA「手机 OTA（原厂包）」。固件检查页只保留一句「检查当前车辆的仪表固件是否有可用更新。」。

## 边界与坑

- 本页结论只到源码与离线契约：合成回执不等于真实仪表固件行为，`WS.2.33` 的默认按键与提示音未做实物验收，AE4 实车 OTA 未验证。
- 刷写中锁屏或切后台会取消并释放；切换账号、车辆或网络会使原确认失效。
- 不要在共享页与 Android 页各写一套版本比较；两处规则必须一致。
- 把"发出 OTA 指令"写成"刷写成功"是最常见的错误描述。

## 验证方式

```bash
node test/coui-meter-display-wire-contract.mjs     # javac/java 直接编译生产 MeterDisplayWire
node test/coui-meter-version-kotlin-parity.mjs     # 共享页 meterVersionAtLeast 真值表
node test/coui-meter-ota-policy-contract.mjs        # 放行表 + 文案与"仅推包"移除
node test/coui-meter-pack-profile-contract.mjs      # 尺寸区间（合成字节数）
node test/coui-detail-presentation-contract.mjs     # OTA 页接线、路由、包校验
node test/coui-gauge-contract.mjs                   # 仪表会话与页面
```

Linux 上跑这些需要 `JAVA_HOME`（JDK 21）、`GRADLE_USER_HOME`（含 Gson/Kotlin 缓存）、`NATIVE_ANDROID_JAR`（`android-37.0/android.jar`）与 `LANG=C.UTF-8`。
