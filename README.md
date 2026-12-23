# 电池健康 · Battery Health

[![Android CI](https://github.com/kcxy001/BatteryHealth/actions/workflows/android.yml/badge.svg)](https://github.com/kcxy001/BatteryHealth/actions/workflows/android.yml)
[![Apache 2.0](https://img.shields.io/badge/base-Apache--2.0-blue.svg)](LICENSE)
[![MITNC-1.0](https://img.shields.io/badge/new%20maintainer%20work-MITNC--1.0-red.svg)](LICENSE-MITNC)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84.svg)](https://developer.android.com/)

[English](README.en.md) · **[下载 APK v1.3.0-preview.1（Android 8.0+）](https://github.com/kcxy001/BatteryHealth/releases/download/v1.3.0-preview.1/BatteryHealth-1.3.0-preview.1.apk)** · [发布说明](https://github.com/kcxy001/BatteryHealth/releases/tag/v1.3.0-preview.1) · [SHA-256 校验](https://github.com/kcxy001/BatteryHealth/releases/download/v1.3.0-preview.1/BatteryHealth-1.3.0-preview.1.apk.sha256)

> **修改声明**　本文件修改自开源项目 [ABattery](https://github.com/abanana84/abattery)（现更名为 [abCheck](https://github.com/abanana84/abCheck)），来源与许可详情见 [NOTICE](NOTICE) 与文末许可说明。

**记录每次充放电，追踪电池容量与健康趋势，并基于本机使用历史预测续航。**

**电池健康**是一款面向 Android 手机和平板的本地电池管理应用，在 ABattery 基础上独立演进。它将实时读数、长期充放电会话、实测容量、健康趋势和个性化续航估计串联起来，让每个结果都有迹可循。无需账号、无广告与统计 SDK、不申请网络权限，所有数据均在设备本地处理。

> **当前状态：** 首个公开版本 `1.3.0-preview.1`（versionCode 17），仍需在更多机型上持续验证。

## 核心功能

| 类别 | 功能说明 |
| --- | --- |
| 实时状态 | 电量、充放电状态、电流、电压、温度、充电功率及状态变化 |
| 实时曲线 | 电流与温度图表，支持 1 分钟 / 10 分钟 / 1 小时 / 12 小时窗口；采样缺口不连线 |
| 充放电历史 | 充电与放电分 Tab 归档，支持分页浏览、日期定位、电量概览、会话详情与原始事件 |
| 容量与健康 | 基于有效充电区段推算满充容量，按 SOC 跨度五档加权汇总；保留历史健康快照，区分实测、设计与系统报告值 |
| 健康趋势 | 展示健康测量点，支持 0～30 天可调拟合窗口、1～365 天或全部日期范围，以及自定义点线颜色 |
| 容量对比 | 对比近期与前一组非重叠合格测量，结合权重与离散度提示变化趋势；样本不足时显示积累状态 |
| 续航预测 | 按本机放电历史分别估算当前/满电下的持续亮屏与待机时间，并提供充满时间依据；异常拟合自动回退至有效亮屏采样 |
| 应用耗电分析 | 可选读取应用使用区间，将实测电荷消耗分配至对应应用或类别，反映该应用前台期间的整机平均耗电率 |
| 电池档案 | 支持登记换电池节点、设计容量、来源与备注；新旧档案独立积累，历史记录完整保留 |
| 提醒与监控 | 分别配置充电、亮屏、灭屏采样间隔；支持充电达到指定电量时提醒、高低温警告，并持久化记录采样停止状态 |
| 数据管理 | 支持日志容量上限与旧数据自动回收；提供带校验的版本化 ZIP 备份，合并恢复并自动跳过重复记录（可选恢复设置） |
| 采集诊断 | 展示各模式下的样本可用率、间隔、缺口及近 24 小时 / 7 天摘要 |
| 自适应界面 | 手机单列、宽屏双列、历史列表/详情分栏，适配分屏、旋转与大字体 |
| 外观与语言 | 支持浅色 / 深色 / 跟随系统，提供 16 种语言选项（中英文完整覆盖新增文本，其余语言缺失条目回退至英文） |

## 界面预览

以下截图采集自 Android 16（API 36）模拟器，使用合成演示数据展示手机与平板窗口下的实际界面布局。截图元数据与校验信息见 [screenshots.json](docs/images/screenshots.json)。

### 手机窗口

| 主页 | 充放电历史 | 续航详情 | 监控设置 |
| --- | --- | --- | --- |
| [![手机主页](docs/images/phone-home.png)](docs/images/phone-home.png) | [![手机历史](docs/images/phone-history.png)](docs/images/phone-history.png) | [![手机续航](docs/images/phone-endurance.png)](docs/images/phone-endurance.png) | [![手机设置](docs/images/phone-settings.png)](docs/images/phone-settings.png) |

### 平板窗口

| 双列主页 | 历史列表与详情分栏 | 双列设置 |
| --- | --- | --- |
| [![平板主页](docs/images/tablet-home.png)](docs/images/tablet-home.png) | [![平板历史](docs/images/tablet-history.png)](docs/images/tablet-history.png) | [![平板设置](docs/images/tablet-settings.png)](docs/images/tablet-settings.png) |

## 安装与使用

前往 [v1.3.0-preview.1 Release](https://github.com/kcxy001/BatteryHealth/releases/tag/v1.3.0-preview.1) 下载签名 APK（支持 Android 8.0+）。

1. 打开主页即可查看实时读数；后台采样默认关闭，需长期记录时手动开启。
2. 在**监控设置**中分别配置充电、亮屏放电和灭屏待机的采样间隔、提醒阈值与日志容量上限。
3. 正常充放电并持续记录。健康度测量依赖可用的电荷计数器与有效充电区段（电量至少上升 10 个百分点）；条件不足时界面会说明原因。
4. 如需按应用查看耗电估算，可按需授予“应用使用访问权”；拒绝后仍可使用整机历史续航估算。
5. 更换电池前可在**电池档案**中登记边界；备份文件通过系统文件选择器保存到本地。

<a id="安装身份与旧数据"></a>

### 安装身份与数据迁移

- **独立包名**：`io.github.kcxy001.batteryhealth`，可与上游 `com.abanana.abattery` 并存安装，不会覆盖原应用或共用数据目录。
- **备份恢复**：旧版本导出的兼容 ZIP 备份可尝试通过系统文件选择器恢复。操作前请保留原应用与原始备份。
- **签名说明**：公开 Release 使用本项目独立的发行签名。若此前自行构建安装过同包名的 Debug APK，请先导出备份再卸载重装。

## 估算原理

应用将电池信息区分为四类，避免与单一厂商百分比混淆：

- **设计容量**：当前电池档案的基准值，来源可为用户手动填写、系统字段或有限的已知机型回退。
- **系统报告容量**：仅在系统或 OEM 提供对应字段时显示，不可读取时保持缺失。
- **实测满充容量**：从有效充电区段按 `容量 = 净充入 mAh × 100 / ΔSOC` 计算。区段需通过计数器范围、时间顺序、采样缺口、反接和跳变校验；单次充电最多选取 SOC 跨度最大的一段。
- **健康快照**：首次产生有效测量时固化当时的容量、设计基准、百分比、权重与算法版本；后续修改设计容量或趋势窗口不会改写历史快照。

应用取当前电池档案中最近 10 次合格测量的加权平均值。权重取决于充电区段的电量变化幅度（ΔSOC）。

| SOC 跨度 | ≥ 60% | 40% ≤ ΔSOC < 60% | 25% ≤ ΔSOC < 40% | 15% ≤ ΔSOC < 25% | 10% ≤ ΔSOC < 15% |
| --- | :---: | :---: | :---: | :---: | :---: |
| **权重** | 1.00 | 0.85 | 0.60 | 0.35 | 0.15 |

健康趋势图中的拟合窗口仅用于可视化观察，不增加样本数量。应用耗电估算需至少两条有效会话且覆盖率达标才会显示，且反映的是该应用前台时的**整机平均消耗**（含屏幕、系统与网络），并非单进程独立功耗。详见[电池估算规则](docs/battery-estimation.md)与[数据含义说明](docs/android-battery-data.md)。

## 权限与隐私

应用**不申请 `INTERNET` 权限**，无广告、内购、账号或统计 SDK，所有记录与计算均在本地完成。

| 权限 | 用途 | 是否可选 |
| --- | --- | :---: |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` / `WAKE_LOCK` | 开启后台监控后持续采样 | 仅开启采样时使用 |
| `POST_NOTIFICATIONS` | 常驻监控通知与电池提醒 | 可选 |
| `RECEIVE_BOOT_COMPLETED` | 若此前已开启采样，则在重启或更新后恢复服务 | 仅开启采样时使用 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 减少系统后台限制，提升采样连续性 | 可选 |
| `PACKAGE_USAGE_STATS` | 读取应用使用区间以估算应用耗电 | 可选 |

- **数据保留**：原始滚动采样默认保留 3 天，会话档案保留 365 天，并受日志容量上限约束。
- **备份与脱敏**：应用无主动上传接口，主动导出的 ZIP 写入用户通过系统文件选择器指定的位置。Android 系统备份（`allowBackup=true`）的行为取决于设备及用户的系统备份设置。部分回归测试样本来自脱敏后的真实设备记录（不含账号、IMEI、Android ID、序列号或真实包名）。

详见 [隐私说明](PRIVACY.md) 与 [回归样本说明](app/src/test/resources/README.md)。

## 兼容性与已知限制

- **系统与构建环境**：最低支持 Android 8.0（API 26），`compileSdk` / `targetSdk` 为 36；构建环境为 JDK 17、Android SDK 36、Gradle 8.14.5 Wrapper。CI 检查结果见 [GitHub Actions](https://github.com/kcxy001/BatteryHealth/actions/workflows/android.yml)，详细验证记录见[验证指南](docs/validation.md#当前候选验证记录)。
- **估算边界**：健康度、满充容量和续航均为基于系统可读信号与本地历史的估算值，不等同于实验室测量或厂商售后诊断。
- **机型差异**：不同厂商开放的电流、温度、容量和循环字段各不相同，缺失项显示为 `N/A`；后台采样频率也会受 Android 电源管理和厂商策略影响。
- **待补验场景**：API 26～29 窗口回退分支、厂商分屏、折叠屏铰链、ChromeOS 键鼠及 TalkBack 朗读尚需在对应设备进一步验证。
- **多语言与性能**：16 种语言中仅中文与默认英文完整覆盖当前新增文本，其余语言缺失项回退为英文；超大规模历史列表与图表切换性能因设备而异。

## 从源码构建

环境要求：JDK 17、Android SDK Platform 36、Gradle Wrapper（仓库自带），以及 Python 3（仅用于规则与资源检查脚本）。

```bash
git clone https://github.com/kcxy001/BatteryHealth.git battery-health
cd battery-health
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows PowerShell 下请使用 `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug`。构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

运行仓库维护检查脚本：

```bash
python3 -B scripts/check_ui_rules.py
python3 -B scripts/generate_locale_strings.py --check
python3 -B -m unittest discover -s scripts/tests -v
```

Release 构建已启用 R8 缩减。仓库不含签名密钥，直接执行 `assembleRelease` 将生成未签名 APK；正式发行包由维护者签名验证后发布至 GitHub Releases。更多细节见[验证指南](docs/validation.md)。

## 后续方向

以下为计划中的演进方向，**尚未在当前版本实现**：

* 基于多层感知机的个性化充电预测，在充电过程中动态更新预计充满时间。
* 在更多设备与使用场景下评估预测模型的跨设备泛化与校准效果。
* 探索用户自愿参与、数据透明且注重隐私的预测测试机制。

详见 [变更记录](CHANGELOG.md)。

## 参与贡献

欢迎提交可复现的 Bug、机型读数差异、翻译、文档修正与代码贡献。提交前请先阅读 [贡献指南](.github/CONTRIBUTING.md) 和 [行为约定](.github/CODE_OF_CONDUCT.md)，并注意去除账号、设备标识、应用使用明细、数据库或完整备份等隐私数据。问题反馈请查看 [SUPPORT.md](.github/SUPPORT.md) 或提交 [GitHub Issue](https://github.com/kcxy001/BatteryHealth/issues)。安全漏洞请参考 [SECURITY.md](SECURITY.md)，勿在公开 Issue 中披露利用细节。

<a id="开发背景与上游关系"></a>

## 来源、许可证与致谢

本项目是 [ABattery](https://github.com/abanana84/abattery)（现 [abCheck](https://github.com/abanana84/abCheck)）的独立衍生作品，非上游官方版本，也不代表上游维护者立场。原项目采用 [Apache License 2.0](LICENSE)，原始版权声明 **Copyright 2026 ABattery contributors** 已完整保留；所有修改过的上游文件均附修改声明，详见 [NOTICE](NOTICE)。

感谢 ABattery 作者与贡献者提供的基础实现。

* 截至提交 `2ba4313538d1` 的内容继续按 [Apache-2.0](LICENSE) 分发。
* 此后由维护者 `kcxy001` 有权授权的原创新增内容及修改中的原创部分，默认采用 [MITNC-1.0](LICENSE-MITNC)（该许可不向 Anthropic 及条款所列关联方授予权利）。
* 上游代码及其他贡献者按 Apache-2.0 提交的内容仍适用 [Apache-2.0](LICENSE)。
* 分发同时包含两类内容的版本时，请保留两份许可文件与 [NOTICE](NOTICE)。

第三方依赖（AndroidX、Jetpack Compose、Kotlin、Hilt、Room、Paging、JUnit 等）均通过 Gradle 版本目录声明并遵循各自开源许可证。

---

**更多文档：** [英文 README](README.en.md) · [隐私说明](PRIVACY.md) · [安全说明](SECURITY.md) · [架构](docs/architecture.md) · [估算规则](docs/battery-estimation.md) · [UI 规范](docs/ui-guidelines.md) · [验证指南](docs/validation.md)
