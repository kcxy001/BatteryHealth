> **修改声明：** 本文件修改自 ABattery，来源与许可见仓库根目录的 NOTICE 和 LICENSE。

# 参与电池健康项目

欢迎贡献可复现的问题、设备读数差异、翻译、文档改进、测试与实现改动。项目重点是让本地电池记录更准确、可解释、可追溯，同时尊重用户数据与设备兼容性。

## 反馈与行为

- 使用本仓库的 [问题与设备表单](https://github.com/kcxy001/BatteryHealth/issues)。说明应用版本、具体构建来源、机型、Android 版本、发生时的电源状态和操作步骤。
- 布局问题请补充横竖屏、分屏、系统字体缩放与页面；估计问题请说明看到的数值及界面给出的依据。不要只写“结果不对”。
- 截图使用当前公开版本的界面。合成演示数据请明确标注，不把模拟器演示当作实体设备证据。
- 不要在 Issue、截图、提交或测试夹具中放入原始数据库、完整备份、应用使用明细、设备序列号、IMEI、Android ID、账号或密钥。发现敏感信息时先私下告知维护者，见 [SECURITY.md](../SECURITY.md)。
- 协作遵守 [行为约定](CODE_OF_CONDUCT.md)。

## 本地开发

准备 JDK 17、Android SDK Platform 36 和 Python 3。仓库自带 Gradle Wrapper，不依赖维护者电脑上的绝对路径或自定义镜像脚本：

```bash
git clone https://github.com/kcxy001/BatteryHealth.git battery-health
cd battery-health
python3 -B scripts/check_ui_rules.py
python3 -B scripts/generate_locale_strings.py --check
python3 -B -m unittest discover -s scripts/tests -v
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows 下把 `./gradlew` 改为 `gradlew.bat`。更多说明见 [验证指南](../docs/validation.md)。如果本机需要临时镜像或代理，只在单次构建命令中设置，不要提交个人网络配置或全局环境改动。

## 修改边界

- 先读 [架构契约](../docs/architecture.md)、[估算规则](../docs/battery-estimation.md) 和 [UI 规范](../docs/ui-guidelines.md)。
- 保留历史 Room schema、有效回归 TSV、算法阈值、备份格式兼容性与核心行为测试。不要为了通过测试而跳过断言、降低精度或删除真实边界覆盖。
- 当前是单 `app` 模块。数据、迁移、估算、设置与界面修改按目的分开，不做与问题无关的架构或 UI 重写。
- 新文字/间距/控件尺寸使用 `AppTextStyles`、`UiSpacing`、`UiSize`、`UiShapes`、`UiLayout` 等语义角色和 `presentation/components` 公共组件。改动共享组件时核对使用场景，并按规范处理例外。
- 注释只说明代码无法表达的意图、契约或长期约束，不把普通命名逻辑重复写成说明。

## 数据与测试夹具

- `app/src/test/resources` 中文件是经脱敏的回归夹具，不是原始用户数据。新增或更新样本前阅读该目录的 [README](../app/src/test/resources/README.md)。
- 不要把原始设备数据库、完整备份、个人配置、日志、真实应用使用明细和课程/实验工程放进仓库。
- 时间轴脱敏须保留会话内采样间隔、时长、跨越当地午夜的关系和同一会话/关联记录的时钟一致性，并同步修正依赖时间戳的测试输入与断言；不能改用大容差掩盖变化。
- 公开截图只在隔离模拟器或经同意且不暴露个人数据的设备上捕获，并记录版本、窗口、数据为合成或真实、文件哈希；不得编辑数值制造功能假象。

## 翻译与资源

`app/src/main/res/values*/strings.xml` 是唯一资源来源。默认英文 XML 定义完整键集；其他语言保留手工翻译、属性和样式，缺失键使用 Android 默认英文回退。不要用固定少量键的生成器整份覆盖语言文件。格式参数、复数/占位符变化必须运行资源检查。

## 提交前

1. 说明用户场景、原行为、修改后行为和未验证范围。
2. 运行受影响的 Python 规则、资源检查、JVM 测试、Lint 与 Debug 构建；触及 Room、备份或界面时补充相应 Android 测试或明确记录为什么未运行。
3. 核对没有密钥、签名文件、个人备份、原始数据、临时截图或构建产物进入提交。
4. 若修改来自上游 ABattery 的文件，保留版权/许可并用简短说明记录修改；新增文件不要声称是上游原作者作品。

## 许可

维护者 kcxy001 在基准提交之后的原创内容适用 [README](../README.md) 所述的 [MITNC-1.0](../LICENSE-MITNC)。其他贡献者的提交内容按 [Apache License 2.0](../LICENSE) 授权。提交即表示你有权按该许可证贡献内容，并同意保留原上游版权、来源说明与修改声明。不要在未确认许可的情况下引入第三方源码、图片、字体、数据或模型。
