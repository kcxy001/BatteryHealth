# 构建、资源维护与验证

规则入口：[架构与数据契约](architecture.md)、[电池估算](battery-estimation.md)、[UI 规范](ui-guidelines.md)。本文件只描述公开源码中的可重复入口；临时日志、模拟数据库和设备备份不应提交到 `docs/` 或 `app/src/main`。

## 构建入口

需要 JDK 17、Android SDK Platform 36 和仓库自带的 Gradle 8.14.5 Wrapper：

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows 使用 `gradlew.bat`，可在命令行环境设置 `JAVA_HOME`、`ANDROID_HOME`，但不要把 `local.properties`、个人目录、代理或镜像提交到仓库。本机如果 Maven Central 受限，应只在单次命令使用自己的 init script；这不属于项目依赖。

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。Release 构建启用 R8 并读取 `app/proguard-rules.pro`，但没有签名配置；普通 `assembleRelease` 生成未签名 APK，维护者在受控环境使用 Android SDK 工具签名并验签后发布。正式签名密钥由维护者管理，不进入 Git、构建缓存提交或公开 Issue。

Android 测试 APK 可通过 `:app:assembleDebugAndroidTest` 生成，设备测试使用显式选择的模拟器序列号；不要对用户实体手机执行会安装、清数据或重设状态的自动化。公开包的源码 namespace 仍为 `com.abanana.abattery`，测试 APK 的包名为 `io.github.kcxy001.batteryhealth.test`，被安装应用的 applicationId 为 `io.github.kcxy001.batteryhealth`。

## UI 与资源

```bash
python3 -B scripts/check_ui_rules.py
python3 -B scripts/generate_locale_strings.py --check
python3 -B -m unittest discover -s scripts/tests -v
```

`check_ui_rules.py` 检查页面文字/尺寸是否使用具名角色或公共组件，并核对 `docs/ui-coverage.csv`。先人工核对范围变化，需要更新映射时运行 `python3 -B scripts/check_ui_rules.py --write-coverage`，随后再只读检查。不要用注释或固定尺寸绕过规则。

默认英文资源为完整键集，其他语言保留手工翻译、属性和样式；缺失条目由 Android 回退到默认资源。`generate_locale_strings.py --check` 校验重复键、未知键和格式参数类型/位置。显式补丁需先完整验证整批更新才能写入；工具不会自动删除缺席键或补造未翻译内容。新增资源先补默认 XML；新增语言先登记 `locales_config.xml` 并提供对应文件。

```bash
python3 -B scripts/generate_locale_strings.py --translations translation.json --output-dir app/build/ui-guidelines/locales-preview
python3 -B scripts/generate_locale_strings.py --translations translation.json --write
```

## 核心检查范围

| 检查 | 覆盖 |
| --- | --- |
| JVM 单元测试 | 充电区段与权重、历史健康快照、居中拟合与显示窗口、异常待机和采样回退、应用分配、容量对比、备份配额、刷新缓存、采集质量、提醒状态机、设置范围与布局几何 |
| `BatteryMigrationTest` | Room 三条历史迁移及原始数据、快照和身份保留 |
| `BatteryFeatureDataTest` | 稳定分页、日期定位、档案分界与延迟初始化、备份身份/幂等/校验/取消/容量、存储维护与回收 |
| `HealthSegmentDataTest` / `HealthCountsDataTest` | 脱敏回放、质量重评、原始事实与旧快照保留、新区段快照、备份兼容 |
| `MonitorSettingsPersistenceTest` | 三种间隔、日志、提醒、停止状态和通知偏好独立保存 |
| `HistoryAnchorTest` / `HistoryFeedbackProbeTest` | 分页/定位、隐藏 Tab、详情返回、状态重建与定位反馈生命周期 |
| `SamplingConcurrencyTest` | 采样锁与数据库门控、慢健康计算不阻塞采样、并发入口只提交一次、恢复不覆盖历史快照 |
| `RuntimePerformanceTest` | 需显式运行和专用模拟器的 70 秒观测，不作为常规短回归 |
| Python 工具测试 | 资源整批补丁/格式参数/不提前写入、UI 覆盖顺序与当前平台一致性 |

脱敏回归夹具说明见 [resources/README](../app/src/test/resources/README.md)。这些文件是测试数据，不是长期用户数据库。要重新引入回归场景，必须保留原算法边界、五档权重、时间跨日关系与断言精度，并先对时间、应用标识、账号和设备信息做隐私审查。

示例（仅针对明确选择的隔离模拟器；实际执行前确认 APK 已更新且实例可丢弃）：

```bash
adb -s emulator-5554 shell am instrument -w -r \
  -e class com.abanana.abattery.data.db.BatteryMigrationTest,com.abanana.abattery.data.db.BatteryFeatureDataTest,com.abanana.abattery.data.db.HealthSegmentDataTest,com.abanana.abattery.data.monitor.MonitorSettingsPersistenceTest,com.abanana.abattery.presentation.history.HistoryAnchorTest \
  io.github.kcxy001.batteryhealth.test/androidx.test.runner.AndroidJUnitRunner
```

`HistoryFeedbackProbeTest` 默认按 instrumentation `assumeTrue` 跳过，需要维护者额外配置专用无障碍自动化和 `historyFeedbackProbe=true` 参数；常规测试的结果不能把它算作通过。`RuntimePerformanceTest` 同样需要显式选择和参数，观察值不能外推到其他设备、历史规模或正式版帧率。

## 截图与发布证据

- 展示图由当前候选 APK 在隔离模拟器上运行实际 Compose 界面取得；演示数据库明确标记为合成数据，不用用户数据库。
- 每张图记录版本、源码/APK 哈希、窗口尺寸、数据性质与文件 SHA-256，见 [截图清单](images/screenshots.json)。
- 公开预发布提供签名 APK 及 SHA-256 校验文件，见 [GitHub Release](https://github.com/kcxy001/BatteryHealth/releases/tag/v1.3.0-preview.1)。调试 APK 仅供本地验证。
- 不要在项目文档或 Git 中保留带有原始实体设备记录、账号、通知、精确使用时间、真实应用使用明细或未脱敏数据库的截图；这些历史材料不随公开仓库分发。

## 当前候选验证记录

2026-12-18 的源码候选已在 Windows、JDK 17.0.20.1+1、Android SDK Platform 36 与 Gradle 8.14.5 Wrapper 上实际运行本地检查：UI 规则为 26 个接入文件、109 条覆盖；16 份语言资源通过（英文和中文各 382 键，其余 14 种各 44 键）；8 项 Python 测试通过；JVM 测试 20 个套件共 126 项、0 失败/错误/跳过；Lint 为 0 错误、50 警告、5 提示；Debug APK、Android 测试 APK 和未签名 Release 配置构建通过。API 36 隔离模拟器上的全量 instrumentation 运行共 30 项：28 项通过，2 项分别因未传入 `capturePerformance=true`、`historyFeedbackProbe=true` 而按设计跳过，不能算作通过。截图验证覆盖浅色、中文界面的手机与平板窗口；本轮没有在公开包上重跑英文、深色、大字体、极低高度、厂商分屏、折叠铰链、TalkBack、API 26～29 或实体真机完整矩阵，也没有宣称远端 GitHub Actions 已运行。公开源码已在只含已提交文件的全新本地克隆中独立完成 Python/JVM/Lint/APK 构建；调试/未签名产物不声称逐字节可复现。

2026-12-19 的预发布构建再次执行 UI 规则、多语言资源检查、8 项 Python 测试、126 项 JVM 单元测试、Debug Lint（0 错误、29 警告、5 提示）、Debug APK 和 R8 Release APK 构建，全部通过。发布 APK 使用独立发行密钥签名，APK 对齐、v2/v3 签名和 SHA-256 校验均通过；在 API 36 隔离模拟器上安装签名后的 APK，冷启动进入主页面并保持前台运行，未发现崩溃。此次签名包仅完成安装和启动冒烟验证，未重新执行完整 Android 仪器测试或实体真机验证。

GitHub Actions 使用仓库中的 [.github/workflows/android.yml](../.github/workflows/android.yml)，权限只有 `contents: read`，依赖公开 Maven 仓库和 Ubuntu 托管 Runner，不引用其他仓库或本机路径。工作流按配置在 main 分支的推送与拉取请求上触发，实际运行结果以仓库的 Actions 页面为准。
