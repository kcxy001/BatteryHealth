# UI 文字、间距与组件规范

本规范适用于所有 App 页面、卡片、图表、弹窗、菜单以及空、忙、禁用、权限不足等状态。覆盖表 [ui-coverage.csv](ui-coverage.csv) 记录实际接入范围；新组件或新场景先复用已有语义角色和公共组件，确不适用时按本文件末尾的例外准则登记，而不是在页面写孤立尺寸。运行入口见 [验证指南](validation.md)。

## 语义来源

- 文字与主题：[Type.kt](../app/src/main/java/com/abanana/abattery/ui/theme/Type.kt)、[UiTokens.kt](../app/src/main/java/com/abanana/abattery/ui/theme/UiTokens.kt)、[Theme.kt](../app/src/main/java/com/abanana/abattery/ui/theme/Theme.kt)。Material 控件继承 `ABatteryTheme` 的 typography/shapes/colors。
- 公共组件：[AdaptiveRows.kt](../app/src/main/java/com/abanana/abattery/presentation/components/AdaptiveRows.kt)、[SettingsControls.kt](../app/src/main/java/com/abanana/abattery/presentation/components/SettingsControls.kt)、[AdaptivePage.kt](../app/src/main/java/com/abanana/abattery/presentation/components/AdaptivePage.kt)、[AdaptiveDialog.kt](../app/src/main/java/com/abanana/abattery/presentation/components/AdaptiveDialog.kt)、[AdaptiveListDetail.kt](../app/src/main/java/com/abanana/abattery/presentation/components/AdaptiveListDetail.kt) 等。
- `presentation/components` 负责复用外观与交互，业务状态、采样和备份仍由原 ViewModel/Repository 负责。

## 文案与信息层级

- 先给结果、数值、必要状态和操作。普通分区至多一句辅助说明；标题和控件已表达的含义不重复。按实际条件保留数据不足、权限受阻、失败恢复与异常原因。
- 原理、完整事件、版本和技术来源通过公共 `ExpandableSection` 按需读取；入口有明确名称、至少 48dp 触控区域和展开/收起语义，展开内容使用既有正文角色和间距，配置变化保留各自状态，新访问默认收起。
- 健康卡片明确为估算，只保留结果、简短质量状态、图表及操作。完整分类计数和容量基准/来源在估计说明中默认可见；测量权重与拟合原理按需展开。
- 会话默认保留原始事实、是否合格、所选区段及主要排除原因；区段与整段区别直接说明。完整原因、评估版本、时间和事件可展开。续航、充满时间与充电证据分别具名，不能把充电误标为放电。
- 容量编辑、档案分界和恢复前的关键后果、受影响数量、保留期与容量阻断直接可见。动作说明实际结果（如“预览分界”“登记更换”“合并恢复”），不用隐藏警告、缩小字号、省略数值或叠加多层确认来减少正文。

## 文字与颜色

| 角色 | 字号 / 行高 | 用途 |
| --- | --- | --- |
| `pageTitle` | 22 / 28sp，Bold | 子页面和弹窗标题 |
| `appTitle` | 15 / 22sp，Bold | 首页品牌栏 |
| `cardTitle` | 18 / 24sp，Bold | 卡片标题 |
| `hero` | 28 / 36sp，ExtraBold | 电量、健康度、剩余续航重点值 |
| `metric` | 22 / 28sp，Bold | 监控统计与图表当前值 |
| `body` | 13 / 20sp | 信息标签、设置标签、正文及必要警告 |
| `value` / `action` | 13 / 20sp，Medium | 行数值、文字按钮、筛选项 |
| `supporting` | 11 / 16sp | 来源、时间、提示、次要说明 |
| `section` | 10 / 16sp，Medium，字距 1sp | 分区标签 |
| `chartLabel` | 10 / 14sp | 图表坐标轴与刻度 |

- T1：按语义而不是旧字号选角色；系统 sans-serif 提供中英文字形回退，不依赖下载字体。
- T2：正文、设置名称、操作和必要警告用 `body` / `action`，辅助说明才用 `supporting`；页面不重新指定 `fontSize`、`lineHeight`、`fontWeight`、`fontFamily` 或 `letterSpacing`。特殊用途先登记具名角色。
- T3：主要文字用 `onSurface`，次要说明 `onSurfaceVar`，操作/选中 `primaryGreen`，提醒 `secondary`，明确错误控件 `error`，图形背景/分隔线 `outlineVariant`。状态不能仅靠颜色表达；只有字符串、没有严重度类型的反馈不通过猜文案着色。
- T4：同一段文字不靠降低字体缩放、负字距、固定高度或省略关键内容来挤入布局；时间、单位、容量、阈值和错误保持完整，容器随换行增高。

## 间距、形状与页面

| 令牌 | 数值 | 用途 |
| --- | ---: | --- |
| `UiSpacing.inline` | 4dp | 紧邻说明、换行动作之间的小间距 |
| `UiSpacing.row` | 6dp | 信息行上下、分行标签 |
| `UiSpacing.item` | 8dp | 标题到内容、相邻元素、分隔线两侧 |
| `UiSpacing.section` | 12dp | 卡片间距、标签与值水平间隔 |
| `UiSpacing.page` | 16dp | 页面左右边距、成对区域间隔 |
| `UiSpacing.card` | 20dp | 卡片内边距、重点内容间隔 |

- S1：按用途选六档常规间距，不临时改成 5、7、10dp；0 仅表示无间隔。
- S2：卡片圆角 16dp，图表背景圆角 12dp；表面与背景来自主题。Material 控件内部边框/轨道/内边距由库负责，不另画近似控件。
- S3：单行被动信息通常为 20sp 行高加上下各 6dp；带操作的行至少 48dp。不把所有信息行拉到 48dp，也不改变文字角色。
- S4：数值设置主页面为标签、数值操作、可选恢复默认的紧凑行；长文可换行增高。采样/充电阈值的滑条在数值编辑弹窗内与精确输入同步，仅保存提交。日志容量与温度阈值保留精确输入。备份动作按可用宽度同行/换行；信息行分隔线 0.5dp，分组分隔线两侧各 8dp。文字操作到独立进度条可见轨道至少 12dp。
- S5：`ScrollablePage` 统一 16dp 左右、8dp 上下、12dp 卡片间距；单列容器最大外宽 720dp（包含左右边距）并居中。宽屏多列上限由具名 `UiLayout` 决定，不按设备型号或屏幕像素猜列数。
- S6：顶栏最小内容高 56dp，可随标题换行增高；固定顶栏 z-index 保持在滚动语义之上并先于正文遍历。装饰图标 18/22dp，交互图标 48dp；细进度条 4dp、重点 8dp。视觉图形小于触控目标时由输入区补足，不放大图形冒充触控区。

## 核心组件契约

| 场景 | 公共组件 | 契约 |
| --- | --- | --- |
| 卡片/分区 | `SectionCard`、`SettingsSection` | 共用内边距、圆角、表面色、分区标签 |
| 标签与值 | `ValueRow`、`InfoRow`、`FeatureInfoRow` | 测两侧文字实际宽度；不足时上下排列，数值完整换行 |
| 标题动作 | `SectionHeader` | 按实际宽度排列，动作不足时换行 |
| 数值设置 | `NumericSetting` / `SettingHeader` | 正常至少 48dp，标签与全部动作实测后决定同行或换行 |
| 开关 | `SwitchRow` | 整行至少 48dp 可点击并带 Switch 语义 |
| 文字动作 | `FineAction`、`SettingsActions` | 13/20sp Medium，至少 48dp，遵守禁用与加载状态 |
| 导航/存储 | `SettingsNavigationRow`、`SettingsFeedback`、`SettingsStorageUsage` | 整行可达，继承角色；不把被动或错误状态换成孤立字号 |
| 数字/确认 | `NumericDialog`、`AdaptiveDialog`、`FineSlider` | 标题/正文/错误/动作继承角色；滑条输入区 48dp、可见拇指 6dp、轨道 3dp；只接管自身方向拖动 |
| 成对内容 | `ResponsivePair` | 宽度不足改为单列，保持阅读顺序 |
| 时间范围/图表 | `TimeRangeChart`、`ChartCanvas`、`BatteryTimeChart` | 选项按真实约束换行，可见高度 32dp时保留至少48dp 触控；选择区与图表间距 16dp；轴边距由标签实测；数据与点击使用同一映射 |
| 弹窗 | `AdaptiveDialog` | 宽度上限 560dp，实际受安全区域约束；高度不超过可用 90%，长文/动作可滚动，键盘/配置变化保留输入草稿 |

## 自适应规则

- A1：先保留字体缩放与完整内容，允许文字换行和组件增高；需要换行的文字不得固定高度。
- A2：标签与值按“文字实测宽度 + 12dp ≤ 可用宽度”判断同行；不足则标签在上、值在下，必要数值不省略。
- A3：动作与成对区域按真实宽度决定换行/单列；成对内容初步门槛为 `可用宽度 / max(fontScale,1) < 300dp` 时单列。应用身份和历史摘要使用各自具名的紧凑容量门槛，不把所有区域统一成同一断点。
- A4：窄屏单列阅读；页面双列、历史分栏与宽度上限按实际窗口尺寸和字体决定，不依赖设备类型、方向标签或物理像素。
- A5：页面和长列表可纵向滚动，安全区域来自 WindowInsets；不嵌套无必要的同向滚动，不要求水平滚动阅读主要信息。
- A6：图表优先扩大轴留白、增高画布，再减少中间刻度；端点也放不下时把完整范围放图表外，不缩小轴文字或让点击/数据使用不同边距。选中状态用稳定数据 ID/时间戳，不缓存像素坐标。
- A7：Compose start/end 与自动镜像返回图标遵循布局方向；横向滑条在 RTL 镜像；无障碍语义使用实际标签、选中、开关、禁用与进度范围。

### 窗口尺寸与布局门槛

| 角色 | 值 | 用途 |
| --- | ---: | --- |
| `UiLayout.singlePaneMaxWidth` | 720dp | 单列外宽上限 |
| `UiLayout.multiPaneMaxWidth` | 1200dp | 宽屏双列/分栏外宽上限 |
| `UiLayout.expandedWidthBoundary` | 840dp | 多层布局的宽度门槛 |
| `UiLayout.compactHeightBoundary` | 480dp | 低于此高度时主要双列退回单列 |
| `UiLayout.cardMinWidth` | 360dp × F | 普通双列卡片最小外宽 |
| `UiLayout.historyListMinWidth` / `PreferredWidth` | 320 / 360dp | 历史列表栏宽 |
| `UiLayout.historyDetailMinWidth` | 480dp | 历史详情栏宽门槛 |
| `UiLayout.statCellMinWidth` | 100dp × F | 完整会话统计最小格宽 |
| `UiLayout.historySummaryCellMinWidth` | 72dp × F | 列表摘要格宽（计入间隔） |
| `UiLayout.appIdentityWithTrailingMinWidth` | 200dp × F | 应用身份行左侧内容门槛 |
| `UiLayout.dialogMaxWidth` / `MaxHeightFraction` | 560dp / 0.9 | 应用自绘弹窗外宽与可用高度上限 |
| `UiChartGeometry.expandedHeight` / `plotMinWidth` | 240dp / 240dp × F | 宽图表初始高度与绘图区门槛 |

`F = max(systemFontScale,1)` 只用于保守的容量判断，不重写 `LocalDensity`，也不把字号除以 F。页面外宽先取 `min(safeWidth,上限)`，扣两侧页面边距后按真实卡片宽度决定列数。主页/设置双列需同时满足宽≥840dp、高≥480dp、候选卡宽≥360dp×F；不满足时单列。历史分栏还要求 `multiInnerWidth ≥ (320+480)dp × F + 16dp`；否则保持单列表/详情导航。只通过正常 Compose 约束和 `BoxWithConstraints`/Layout 测量，不读取设备型号或强制固定方向。

双列采用紧密排列：按原内容顺序把下一张卡放在当前较短的列，同高优先 start 列；列间 16dp、卡片间距 12dp，不为对齐行高拉伸短卡。整行图表或反馈形成屏障，之后继续紧密排放。LazyColumn 用在长历史列表，页面共用一个纵向滚动容器时不要再嵌套同向滚动。

历史列表和详情各有 `LazyListState`；稳定的 Tab、筛选、日期锚点、相对位置、图表选择、详情 ID 保存在小型 `SavedStateHandle`/Saveable 状态，不把整页记录或数据库复制进 Bundle。窄/宽切换保留当前列表/详情和返回语义：宽屏切换会话不叠同级页面，退出详情回列表；从主页进详情返回主页。窗口变化不重复保存、请求权限或启动采集。

### 弹窗、图表与状态

- `AdaptiveDialog` 用父窗口约束处理宽度和可用高度，不把配置高度误当成真实窗口；安全区域和 IME 只消费一次，正文资源不足时标题/动作与正文按可达方式滚动。数字输入的错误、默认、待确认缩容保持到保存/取消；改变窗口不提交草稿。
- 子页面/弹窗页标题用统一 `pageTitle`/公共顶栏；设置/档案/估计说明有清楚上下级。核心图表卡片的内宽不足 `240dp×F` 时占整行，仍不足（如 320dp/2 倍字体）可外置范围并减少中间刻度，保证关键值/端点/缺口可读，不强加横向溢出。
- 页面共用一个滚动容器时，只在稳定卡片 ID 和卡内相对位置做重排恢复，不承诺相同像素偏移；接近页尾允许夹取。普通 reading/刷新不触发程序化滚动。
- 状态归属：采样、提醒、档案、备份归 Repository/ViewModel；数字编辑、弹图、图表选择、页面锚点归可保存的 UI 状态。不在列数分支里创建两份 ViewModel、权限请求、收集任务或业务副作用；重配和进程恢复验证不能仅靠预览或浏览器样例。

## 例外登记

只有下列特征存在时才能登记具名例外并说明原因、触发条件、保留语义、可变几何和验证场景：

| 编号 | 位置 / 原因 | 必须保留 / 可适配 |
| --- | --- | --- |
| E1 | 首页品牌栏含两个常驻操作，与子页标题用途不同 | 用 `appTitle`，图标 48dp；标题可换行增高 |
| E2 | Canvas 坐标刻度是数据图物理几何 | 用 `chartLabel`/`UiChartGeometry`；测量轴留白、增高、减刻度或外置范围，保持数据/点选映射 |
| E3 | 历史电量柱、固定百分比轴、屏幕区间/时间轨 | 单独具名图形几何；保留 0～100 轴、顺序、缺口和点击语义，标签用角色，点击区 ≥48dp 或整图可选 |
| E4 | 滑条、细进度条和装饰图标 | 可见图形与触控目标分别定义；不把图形补到 48dp 或减小输入区 |
| E5 | 历史列表摘要、应用身份行需要紧凑阅读和数值归属 | 仍用正文/值/辅助角色，保留完整时间/单位/名称/顺序；按 72dp×F、100dp×F、200dp×F 等容量门槛减列或换行，右块最多半宽 |
| E7 | 旧设置/备份结果仅传 String，无严重度类型 | 保留完整结果文本与原回调，用 `body`/`onSurface`，不按文案猜颜色；后续改为结构化状态再映射 |
| E8 | Material 3 默认 AlertDialog 宽度/固定标题动作不适合小屏键盘 | 共享弹窗外壳统一宽度/高度/安全区/滚动/动作排列，不改业务回调或校验规则 |
| E9 | 历史具有稳定列表/详情关系 | 触发 L3 的宽高/字体门槛，保留查询、筛选、定位、来源返回，支持并排或单目的地与各栏滚动 |
| E10 | 估计说明/会话详情需要连贯长阅读 | 任何窗口显式单列、外宽≤720dp，保留字段/来源/证据/应用及滚动 |
| E11 | 原平台日期/时间窗不共享应用弹窗外壳 | 用明确日期/24 小时输入的共享弹窗，保留本地时区/毫秒/分钟精度和草稿 |
| E12 | 通知权限、使用访问权、电池优化、SAF 由系统拥有 | App 保留 Intent/ActivityResult 入口与返回；文案走公共角色，系统窗口行为交由 Android，验证覆盖真实设备条件 |

无适用规则时依次判断：能否复用现有角色与组件；能否用 A1～A7 重新排列/测量；是否确属图表几何或新信息角色。仍不适用才新增具名角色/令牌并登记例外，写明源码、用户可见原因、触发条件、不可变语义、可变布局与最小/大字体/语言/状态验证案例。不得只写“特殊页面”或靠永久 `epoch`/suppress 隐藏新例外。

## 覆盖与验证

运行 `python3 -B scripts/check_ui_rules.py` 检查孤立文字/尺寸、关键文字截断、字体缩放覆盖与组件映射。修改组件范围先用 `--write-coverage` 生成 `docs/ui-coverage.csv`，再检查工作树差异并重跑只读校验；映射应同时覆盖 Windows 与大小写敏感 Linux。

当前公开候选本轮在 API 36 隔离模拟器上实际查看了浅色、中文的手机与平板窗口（单列、双列、历史分栏）；未在公开包上重新执行英文、深色、代表性大字体、极低高度键盘、运行中重配、TalkBack 朗读、厂商分屏、折叠铰链、API 26～29 或全部忙状态的完整矩阵。运行结果见 [验证指南](validation.md#当前候选验证记录)，截图范围和合成数据性质见 [截图清单](images/screenshots.json)。
