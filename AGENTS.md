# 项目维护与自动化贡献约束

本文件面向在本仓库工作的贡献者与自动化编码代理。参与本项目即需遵守 [行为约定](.github/CODE_OF_CONDUCT.md)、[贡献指南](.github/CONTRIBUTING.md) 和 [许可证](LICENSE)。

## 先读

- 来源与修改声明：[NOTICE](NOTICE)、[README](README.md)。
- 数据与职责：[docs/architecture.md](docs/architecture.md)。
- 估算边界：[docs/battery-estimation.md](docs/battery-estimation.md)。
- UI 规则：[docs/ui-guidelines.md](docs/ui-guidelines.md)、[覆盖表](docs/ui-coverage.csv)。
- 可重复检查：[docs/validation.md](docs/validation.md)。

## 硬约束

- 不提交真实用户数据库、完整备份、原始设备采样、个人截图、账号、设备序列号、IMEI、Android ID、密钥、签名文件、本地路径、代理或其他工具的会话记录。
- 保持 Apache-2.0 的 `LICENSE`、原版权与 `NOTICE`；修改上游来源文件用适合其格式的简短声明保留修改事实。不要把上游工作说成本项目独立开发，也不要暗示官方认可。
- 不因整理文档/界面顺便修改估算阈值、权重、数据保留期、备份版本、迁移版本或数据含义。要改必须单独说明理由、兼容性、迁移影响并补断言和回归。
- 保留全部既有测试与回归场景。不得通过跳过、删除、降低断言精度、扩大容差、隐藏失败来获得绿色结果；数据脱敏必须同步改输入/断言并证明算法边界仍被覆盖。
- 无新的网络权限、统计 SDK、账号、广告或上传接口；机器学习预测与用户可选共享仅是未来规划，不是现有功能。
- 不创建远端仓库、推送、打标签、发布 APK 或更改仓库可见性/设置，除非用户在当次任务中明确授权这些外部操作。签名与发布密钥不入库。
- 不使用真实手机/平板做未经许可的安装、卸载、重置或覆盖；设备自动化仅使用明确可丢弃的模拟器/测试实例。

## UI 与资源

- 新增/修改 UI 使用 `AppTextStyles` 等语义角色、`UiSpacing`/`UiSize`/`UiShapes`/`UiLayout` 令牌与 `presentation/components` 公共组件；不在页面写孤立尺寸或字体缩放覆盖。
- 长内容先换行/增高，保留数值与单位、48dp 交互区、系统字体缩放与 RTL。例外按规范登记，不靠 `epoch`/suppression 临时绕过。
- UI 改动运行 `python -B scripts/check_ui_rules.py`。只有核对映射范围变化后才用 `--write-coverage`，并重跑只读检查。
- `app/src/main/res/values*/strings.xml` 是唯一资源源；默认英文完整，其他语言保手工内容并允许默认英文回退。运行 `python -B scripts/generate_locale_strings.py --check`，不用固定键表整份覆盖资源。
- 截图/临时产物写入忽略的构建目录，不放长期文档；正式入库截图必须有清晰数据性质、当前版本来源与哈希。演示数据要标注为合成，不能伪造成真机或真实用户记录。

## 验证

```bash
python -B scripts/check_ui_rules.py
python -B scripts/generate_locale_strings.py --check
python -B -m unittest discover -s scripts/tests -v
./gradlew testDebugUnitTest lintDebug assembleDebug
# Windows: gradlew.bat ...；可选 :app:assembleDebugAndroidTest 与明确模拟器上的 instrument 测试
```

- 改动 Room/备份/档案/权限时，除 JVM 测试外补充或明确验证对应 Android 测试；未执行的项目如实写“未验证”，不标记为通过。
- 报告实际命令、环境、失败/跳过与范围。构建要能在干净的独立源码副本中完成，不能依赖未跟踪文件、本机目录、未纳入仓库的本地脚本或隐藏缓存。
- 文档中相对链接必须能解析；发布候选记录要与当前源码、版本、APK 哈希和测试产物对应。

## 资产与隐私

- 修改前后检查文本、二进制、图片元数据、脚本和 Git 作者身份；使用本地静态扫描并人工复核，不上传项目或凭据到第三方检测服务。
- 新第三方依赖/字体/图标/图片须先确认许可，不引入不明来源或付费受限资产。
- 测试样本去标识后仍要检查组合可识别性；仅平移时间不够时改用能复现算法边界的合成样本，并在内部维护记录保留映射，不把映射表放公开仓库。
