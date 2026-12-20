> **修改声明：** 本文件修改自 ABattery，来源与许可见仓库根目录的 NOTICE 和 LICENSE。

# 电池健康 · Battery Health

**[下载 APK v1.3.0-preview.1（Android 8.0+）](https://github.com/kcxy001/BatteryHealth/releases/download/v1.3.0-preview.1/BatteryHealth-1.3.0-preview.1.apk)** · [发布说明](https://github.com/kcxy001/BatteryHealth/releases/tag/v1.3.0-preview.1) · [SHA-256 校验文件](https://github.com/kcxy001/BatteryHealth/releases/download/v1.3.0-preview.1/BatteryHealth-1.3.0-preview.1.apk.sha256)

**记录每次充放电，理解电池容量与健康趋势，并按自己的使用历史估计续航。**

电池健康是一个面向 Android 手机和平板的本地电池管理应用，基于开源项目 ABattery 持续二次开发。它把实时读数、长期充放电会话、实测容量、健康趋势和个性化续航估计连接起来，让你能查看每个结果依据了哪些记录。应用不需要账号，不含广告或统计 SDK，也不申请网络权限。

> **项目状态：首个开源预发布版本 `1.3.0-preview.1`（versionCode 17）。** 本项目是 ABattery/abCheck 的独立衍生版本，已提供签名 APK。预发布版本仍需更多设备上的验证。

[![Android CI](https://github.com/kcxy001/BatteryHealth/actions/workflows/android.yml/badge.svg)](https://github.com/kcxy001/BatteryHealth/actions/workflows/android.yml)
[![Apache 2.0](https://img.shields.io/badge/base-Apache--2.0-blue.svg)](LICENSE)
[![MITNC-1.0](https://img.shields.io/badge/new%20maintainer%20work-MITNC--1.0-red.svg)](LICENSE-MITNC)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84.svg)](https://developer.android.com/)



## 开发背景与上游关系

项目起点是 [abanana84/abattery](https://github.com/abanana84/abattery)（现更名为 [abCheck](https://github.com/abanana84/abCheck)）。本仓库在保留原项目 [Apache License 2.0](LICENSE) 与版权声明的前提下，按自身使用需求重新实现了充放电会话历史、有效充电区段测量、健康快照、个性化续航、应用耗电分析、电池档案、本地备份恢复、自适应布局和采集诊断等功能。

本仓库使用全新的公开 Git 历史，只包含经过审计的当前源码、测试与文档，不携带开发过程材料。**仓库不包含原始设备数据库、完整备份及直接设备标识。部分算法回归测试使用经过时间转换和应用名称分类处理的真实设备样本；项目展示截图均采用合成演示数据。** 上游名称仅用于说明来源；本项目不是 ABattery 官方版本，也不代表上游维护者的立场。公开安装包使用独立的 applicationId `io.github.kcxy001.batteryhealth`，可与上游 `com.abanana.abattery` 同时安装，不需要替换或覆盖上游应用。

## 已实现的功能

| 场景 | 当前实现 |
| --- | --- |
| 实时状态 | 电量、充电/放电状态、电流、电压、温度、充电功率，以及本机充电状态变化 |
| 实时曲线 | 电流与温度图，支持 1 分钟、10 分钟、1 小时、12 小时窗口；缺失和缺口不连线 |
| 充放电历史 | 充电、放电分 Tab 归档；分页列表、日期定位、电量概览、单次会话详情与原始事件 |
| 容量与健康 | 从有效充电区段推算满充容量，按电量跨度五档加权汇总；保存历史健康快照，区分实测、设计和系统报告值 |
| 健康趋势 | 健康测量点、可调拟合窗口（0～30 天）、1～365 天或全部日期显示范围、测量点与拟合线颜色自定义 |
| 容量对比 | 对比近期与前一组非重叠合格测量，按权重与样本离散程度提示变化方向；数据不足时明确显示积累状态 |
| 续航预测 | 根据本机放电历史分别估计当前/满电的持续亮屏和待机时间，并给出充满时间依据；异常拟合可回退到有效亮屏采样 |
| 应用耗电分析 | 可选读取应用使用区间，把会话内实测电荷下降分配给对应应用或通用类别，解释前台使用期间整机的平均耗电率 |
| 电池档案 | 登记电池更换边界、设计容量、来源与备注；旧档案的会话和健康快照继续保留，新电池独立积累 |
| 提醒与监控 | 分别配置充电、亮屏、灭屏采样间隔；充电到量提醒、高温/低温警告；持久记录采集停止状态 |
| 本地数据管理 | 日志容量上限与旧数据回收；带校验的版本化 ZIP 备份；按记录身份合并恢复、幂等跳过重复、设置恢复可选 |
| 采集质量与诊断 | 查看不同采集模式的样本可用率、间隔、缺口和最近 24 小时/7 天摘要；读取状态分类不记录原始异常内容 |
| 自适应界面 | 手机单列、宽窗口紧密双列、历史列表/详情分栏；窄窗口、大字体、旋转或分屏时保留关键状态 |
| 外观与语言 | 浅色/深色/跟随系统、16 种应用语言选择；中英文覆盖新增内容，其余语言为已有翻译加默认英文回退 |

所有界面都来自当前源码的真实 Compose 页面，没有为截图或展示单独伪造页面。

## 界面预览

以下截图来自 **本公开候选版本在隔离 Android 16/API 36 模拟器上的实际界面**，分别以手机和平板窗口尺寸采集。图中记录为明确标识的**合成演示数据**，用于展示布局和已实现功能，不是实体设备上的个人记录，也不是未经处理的真实样本。手机与平板截图未通过图像编辑改写应用内容。

### 手机窗口

| 主页 | 充放电历史 | 续航详情 | 监控设置 |
| --- | --- | --- | --- |
| [![手机主页](docs/images/phone-home.png)](docs/images/phone-home.png) | [![手机历史](docs/images/phone-history.png)](docs/images/phone-history.png) | [![手机续航](docs/images/phone-endurance.png)](docs/images/phone-endurance.png) | [![手机设置](docs/images/phone-settings.png)](docs/images/phone-settings.png) |

### 平板窗口

| 双列主页 | 历史列表与详情分栏 | 双列设置 |
| --- | --- | --- |
| [![平板主页](docs/images/tablet-home.png)](docs/images/tablet-home.png) | [![平板历史](docs/images/tablet-history.png)](docs/images/tablet-history.png) | [![平板设置](docs/images/tablet-settings.png)](docs/images/tablet-settings.png) |

截图所用的版本、窗口、数据来源、像素尺寸和 SHA-256 见[截图与演示数据说明](docs/images/screenshots.json)。

## 安装与使用

从 [v1.3.0-preview.1 Release](https://github.com/kcxy001/BatteryHealth/releases/tag/v1.3.0-preview.1) 下载签名 APK，最低支持 Android 8.0。

1. 打开主页查看实时读数；后台采样默认关闭，需要长期记录时手动开启。
2. 在监控设置中分别设置充电、亮屏放电与灭屏待机的采样间隔，以及提醒和日志容量。
3. 持续记录正常充放电。健康测量需要可用的电荷计数器和有效充电区段（至少跨越 10 个百分点）；不足时界面会说明积累状态或排除原因。
4. 如需应用耗电估计，再授予系统的“应用使用访问权”；可以拒绝，此时仍可使用整体历史估计。
5. 更换电池前在电池档案登记边界；备份通过系统文件选择器选择本地保存位置。

### 安装身份与旧数据

- 包名：`io.github.kcxy001.batteryhealth`。公开包是**独立安装身份**，不是原有 `com.abanana.abattery` 安装或上游包的原位升级；不会共用 Android 应用沙盒数据目录，也不会覆盖它们的安装。
- 旧版本中导出的兼容 ZIP 备份可由新包通过系统文件选择器尝试恢复；恢复前请保留原应用和完整备份，不要删除唯一原始记录。本公开包未在真实用户手机上执行跨包升级或迁移。
- 公开 Release 使用本项目的独立发行签名。此前安装过相同包名的自行构建 Debug APK 时，请先导出兼容备份；由于签名不同，首次改用 Release APK 需要重新安装。

## 电池容量和健康度如何估算

电池健康度不是简单地读取一个厂商百分比。当前实现区分四类信息：

- **设计容量**：当前电池档案的基准，来源可以是用户填写、系统字段或有限的已知机型回退。
- **系统报告容量**：系统或 OEM 确实提供时才显示；不同厂商字段不同，不可读取时保持缺失。
- **实测满充容量**：从所选会话内的有效充电区段推算，`容量 = 净充入 mAh × 100 / ΔSOC`。区段必须满足计数器范围、时间顺序、缺口、反接和跳变等检查；一次充电最多取 SOC 跨度最大的一段。
- **健康快照**：首次得到有效测量时保存当时的容量、设计基准、百分比、权重和版本；之后修改设计容量或趋势窗口不会回写旧快照。

合格测量按所跨 SOC 分为五档权重（60 点及以上 1.00，40～不足 60 为 0.85，25～不足 40 为 0.60，15～不足 25 为 0.35，10～不足 15 为 0.15）。当前综合容量使用活动档案最近十次合格测量的加权平均；健康图表中的拟合窗口是观察方式，不增加测量样本，也不代表校准证明。

亮屏与待机分别估计；应用耗电估计只会在至少两条会话且覆盖足够时显示，否则回退到整体历史。应用耗电率反映该应用前台时**整台设备**的消耗，包含屏幕、系统和网络负载，不是进程独立功耗。详细规则和边界见[电池估算规则](docs/battery-estimation.md)与[数据含义说明](docs/android-battery-data.md)。

## 权限与隐私

- 不申请 `INTERNET`，没有广告、内购、账号或统计 SDK；记录和计算均在设备本地完成。
- 必需/场景权限：`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`WAKE_LOCK` 用于用户开启后的持续采样；`POST_NOTIFICATIONS` 用于常驻通知和电池提醒；`RECEIVE_BOOT_COMPLETED` 仅在用户此前已开启采样时于重启或应用更新后恢复服务；`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 是可选的后台运行设置；`PACKAGE_USAGE_STATS` 是可选的应用使用访问权。
- 原始滚动采样按当前规则保留 3 天，会话档案保留 365 天，并受用户设置的日志容量上限约束。应用没有主动上传接口；主动导出的 ZIP 会写到用户通过系统选择的位置。Android 系统备份（`allowBackup=true`）是否上传取决于设备和用户的系统备份设置，可能由系统备份提供方管理。
- 公开测试样本已经脱敏，不包含账号、设备序列号、IMEI、Android ID、真实应用包名、数据库或完整备份。详情见 [隐私说明](PRIVACY.md) 与 [回归样本说明](app/src/test/resources/README.md)。

## 兼容性与验证范围

- 最低支持 **Android 8.0/API 26**，`compileSdk`/`targetSdk` 为 **36**。构建使用 JDK 17、Android SDK 36、Gradle 8.14.5 Wrapper。
- 本轮公开候选的 JVM 回归在 Windows/JDK 17 实际执行；APK 构建、Lint 与独立副本验证结果见[本次验证记录](docs/validation.md#当前候选验证记录)。配置的 GitHub Actions 在 Ubuntu/JDK 17 上执行同样的源码检查，实际运行结果见仓库 Actions 页面。
- 早期版本（1.2.3）的本地记录中有 Xiaomi 14（Android 16/API 36）与 nubia NP05J 平板（Android 16/API 36）的真机浏览、安装与界面捕获；这些是历史材料来源，**不等于**本公开包已在这两台实体设备上重新验收。当前公开界面图来自 API 36 隔离模拟器。
- 不同厂商对电流、温度、容量、循环和充放电计数的公开程度不同；缺失值会显示为 `N/A` 或说明不足，不做跨机型准确率承诺。API 26～29 的窗口回退分支、厂商分屏、折叠铰链、ChromeOS 键鼠、TalkBack 实际朗读仍需在对应设备补验。

## 当前限制

- 这是预发布版本，尚未完成所有设备和使用场景的验证。
- 健康度、满充容量和续航都是基于设备可读信号与本地历史的估算，不等同于实验室测量或厂商服务诊断；充电与使用方式变化会影响结果。
- 部分设备不提供电荷计数器、设计容量、满充容量或循环信息；应用只能显示已有数据或要求继续积累。
- 后台采样的实际频率受 Android 电源管理和厂商策略影响；应用显示逻辑出于省电考虑并非每个读秒都触发。
- 应用使用分析需要可选权限；没有权限时不能展示按应用分解，且应用排行仅用于参考使用场景。
- 16 种语言中，中文和默认英文覆盖当前新增文本；其余语言保留原有翻译，缺失条目显示英文回退，并非 16 种语言均完整翻译。
- 大型历史列表和图表切换的滚动性能依设备、系统与数据规模而异；本轮未宣称所有性能场景通过。

## 从源码构建

需要 JDK 17、Android SDK Platform 36、Gradle Wrapper（仓库自带）和 Python 3（仅资源/规则检查用）。无需本机特定绝对路径、自定义 Maven 代理或隐藏脚本。

```bash
git clone https://github.com/kcxy001/BatteryHealth.git battery-health
cd battery-health
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows 下使用 `gradlew.bat`。Debug APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。运行仓库维护检查：

```bash
python3 -B scripts/check_ui_rules.py
python3 -B scripts/generate_locale_strings.py --check
python3 -B -m unittest discover -s scripts/tests -v
```

Release 构建已启用 R8 代码缩减并保留必要规则；仓库**不包含**签名配置或密钥。默认 `assembleRelease` 生成未签名产物；维护者在受控环境签名并验证后，将发行 APK 上传至 GitHub Release。构建与验证细节见 [验证指南](docs/validation.md)。

## 后续方向

以下是规划方向，**不是当前已发布功能**，本轮未实现：

- 基于多层感知机的个性化充电预测，以及在充电过程中动态更新预计充满时间。
- 用更多设备和更丰富场景评估预测模型的跨设备泛化与校准，不把课程实验、未公开的个人数据或未经检验的准确率宣传为产品结果。
- 由用户自主选择是否参与、先了解数据内容和目的的预测测试机制，以及注重隐私的数据共享接口。

本轮公开仓库不包含机器学习课程作业、训练脚本、模型权重、个人设备数据库或数据上传接口；在另行设计、评审和授权之前，不会引入新的网络权限、统计 SDK、广告或账号系统。详见 [变更记录](CHANGELOG.md)。

## 参与贡献

欢迎提交可复现的问题、设备读数差异、翻译、文档修正、测试和实现。先阅读 [贡献指南](.github/CONTRIBUTING.md) 与 [行为约定](.github/CODE_OF_CONDUCT.md)。提交前请去除账号、设备标识、应用使用明细、原始数据库和完整备份；不要公开安全漏洞的可利用细节。问题与设备反馈入口见 [SUPPORT.md](.github/SUPPORT.md) 和仓库 Issue 模板（[GitHub Issues](https://github.com/kcxy001/BatteryHealth/issues)）。

## 来源、许可证与致谢

本项目是 [ABattery](https://github.com/abanana84/abattery)（现 [abCheck](https://github.com/abanana84/abCheck)）的独立衍生作品。原始项目采用 [Apache License 2.0](LICENSE)，原始版权声明为 **Copyright 2026 ABattery contributors**，已完整保留。我们感谢 ABattery 作者与贡献者提供的基础实现；上游贡献不等同于本项目的独立开发成果。

相较上游，本仓库新增并调整了会话记录与健康分析、应用耗电、多档案、备份恢复、自适应界面、诊断与本地化等实现，修改过的上游文件附有修改声明；见 [NOTICE](NOTICE)。

截至提交 `2ba4313538d1` 的项目内容继续按原许可分发。此后，维护者 kcxy001 有权授权的原创新增内容及修改中的原创部分默认采用 [MITNC-1.0](LICENSE-MITNC)，该许可不向 Anthropic 及条款所列关联方授予权利。上游代码及其他贡献者按 Apache-2.0 提交的内容仍适用 [Apache-2.0](LICENSE)。分发包含两类内容的版本时，请保留两份许可和 [NOTICE](NOTICE)。

第三方依赖通过 Gradle 版本目录声明，均为其各自许可证下的开源库（AndroidX、Jetpack Compose、Kotlin、Hilt、Room、Paging、JUnit 等）；没有随仓库分发需要额外授权的付费字体或第三方图片。ABattery 的名称仅用于来源说明，不代表本项目得到上游官方认可。

---

更多文档：[英文 README](README.en.md) · [隐私说明](PRIVACY.md) · [安全说明](SECURITY.md) · [架构](docs/architecture.md) · [估算规则](docs/battery-estimation.md) · [UI 规范](docs/ui-guidelines.md) · [验证指南](docs/validation.md)
