> **修改声明：** 本文件修改自 ABattery，来源与许可见仓库根目录的 NOTICE 和 LICENSE。

# 电池健康：使用与反馈

主页显示实时状态和健康趋势，续航详情解释亮屏/待机估计，历史页保存每次充放电，监控设置管理采样、提醒、日志和本地备份。首次使用时需要积累正常记录；出现“样本较少”、异常样本提示或缺失读数时，可进入估计说明与会话详情查看依据。

## 常见情况

- **健康度还没有结果**：需要设备可读取的电荷计数器、有效采样顺序和至少 10 个百分点的有效充电区段；不要求每次从 0% 充到 100%，但缺失或异常区段会被排除并说明。
- **后台记录中断**：检查采样开关，以及系统的通知、后台运行、自启动和省电设置。更短间隔不保证系统在休眠时严格按秒唤醒，也不代表耗电成本更低。
- **续航和一天实际使用时间不同**：界面分别给出持续亮屏、待机及条件充满时间；真实混合使用受负载、温度、网络和系统策略影响。
- **换电池后想保留记录**：先在电池档案登记分界；旧会话和健康快照不会因当前设计容量修改而重算。
- **设备读不到某项数据**：按 [读数说明](docs/android-battery-data.md) 区分系统缺失与本地估计，再参考 [预估规则](docs/battery-estimation.md)。不要用别的项目或别的机型的截图充当本机证据。
- **升级到独立公开包**：`io.github.kcxy001.batteryhealth` 不是原包原位升级。旧版本的兼容 ZIP 备份可通过系统选择器导入；在实体手机试验前保留原安装与完整备份，不要删除唯一记录。

## 问题与反馈

目标仓库为 `https://github.com/kcxy001/BatteryHealth`（首次公开发布前尚未创建）。发布后请使用该仓库的 [问题反馈](https://github.com/kcxy001/BatteryHealth/issues/new?template=bug.yml)、[设备情况](https://github.com/kcxy001/BatteryHealth/issues/new?template=device-compatibility.yml) 或 [功能建议](https://github.com/kcxy001/BatteryHealth/issues/new?template=feature.yml) 表单；请提供版本、安装来源、机型和 Android 版本、可重复步骤及已验证/未验证范围。

不要发送原始数据库、完整备份、账号、序列号、IMEI、应用使用明细或未脱敏截图。构建与开发说明见 [README](README.md)、[贡献指南](CONTRIBUTING.md) 与 [验证指南](docs/validation.md)；漏洞请按 [安全说明](SECURITY.md) 私下报告。
