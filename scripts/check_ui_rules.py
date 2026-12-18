"""Check shared UI rules and write the component coverage map without launching devices."""
import argparse
import csv
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / 'app/src/main/java/com/abanana/abattery'
COVERAGE = ROOT / 'docs/ui-coverage.csv'

MIGRATED = {
    'presentation/battery/BatteryScreen.kt': ('首页六卡、标题、值行、监控和图表入口', 'A1,A2,A3,A4,L1,L3,L4,L5,L8'),
    'presentation/components/AdaptivePage.kt': ('窗口提供、紧密双列页、稳定卡片和滚动锚点', 'A4,A5,A7,L1,L2,L3,L4,L5,L6,L8'),
    'presentation/components/AdaptiveGeometry.kt': ('窗口容量、短列排列和锚点恢复计算', 'L2,L3,L4,L5,L8'),
    'presentation/components/AdaptiveListDetail.kt': ('历史栏宽、同树宽窄排列与独立滚动', 'A4,A5,L1,L2,L5,L8,L9,E9'),
    'presentation/components/AppIdentity.kt': ('应用图标加载、身份行、可选右侧数值及完整文字', 'A1,A2,A3,A4,E5'),
    'presentation/components/AdaptiveDialog.kt': ('统一安全宽高、可滚动正文/动作和键盘', 'A1,A3,A5,L7,E8'),
    'presentation/components/ACheckTopBar.kt': ('首页栏、主题菜单和关于弹窗', 'A1,A5,E1'),
    'presentation/components/AdaptiveRows.kt': ('信息行、标题栏、数值操作、开关、成对布局和滚动页', 'A1,A2,A3,A4,A5,A7'),
    'presentation/components/SettingsControls.kt': ('设置分区、具状态语义的按需展开、数字编辑、导航、动作、存储和反馈', 'A1,A2,A3,A4,A5,A7,E7,E8,L7,L8'),
    'presentation/components/BatteryCharts.kt': ('时间筛选、健康/实时图表和点选说明', 'A1,A2,A6,E2,L6,L8'),
    'presentation/components/ChartColorSetting.kt': ('图表 RGB/HEX 颜色草稿、预览、保存及主题默认恢复', 'A1,A2,A3,A5,A7,E2,E8,L7,L8'),
    'presentation/components/FeatureControls.kt': ('返回栏、动作、信息行和滑条', 'A1,A2,A5,A7,E4'),
    'presentation/components/InfoRow.kt': ('带分隔线的信息行', 'A1,A2'),
    'presentation/components/SectionCard.kt': ('卡片容器', 'A4,A5'),
    'presentation/components/SectionLabel.kt': ('分区标签', 'A1'),
    'presentation/locale/LanguagePickerDialog.kt': ('语言选择、单选行和滚动弹窗', 'A1,A5,L7'),
    'presentation/settings/MonitorSettingsScreen.kt': ('设置订阅、权限与缩容确认、稳定页面分区及回调', 'A1,A2,A3,A4,A5,A7,E7,L3,L4,L5,L7,L8'),
    'presentation/settings/MonitorSettingsCards.kt': ('采样/存储、提醒和档案的纯视觉卡片及紧凑公共设置行', 'A1,A2,A3,A4,A5,A7,E7,L3,L4,L5,L8'),
    'presentation/settings/SamplingQualityCard.kt': ('采集窗口、模式统计、字段可用率及按需展开的诊断来源', 'A1,A2,A3,A4,A5,A7,L3,L4,L5,L8'),
    'presentation/settings/BackupSection.kt': ('紧凑备份动作组、状态和恢复确认', 'A1,A3,A5,A7,E7,E8,L7,L8'),
    'presentation/battery/BatteryLifeScreen.kt': ('续航紧密双列、重点值、统计行及应用身份行', 'A1,A2,A3,A4,A5,L3,L4,L5,E5'),
    'presentation/history/HistoryScreen.kt': ('历史分栏、独立滚动、定位和返回、紧凑摘要与响应统计格', 'A1,A2,A3,A4,A5,L5,L8,L9,E3,E5,E9'),
    'presentation/history/SessionDetailScreen.kt': ('复用详情、质量证据、缺失/失败、完整应用列表', 'A1,A2,A3,A4,A5,L5,L8,E5,E10'),
    'presentation/history/SessionBatteryChart.kt': ('电量柱、实测轴、缩放刻度和分类数据平移', 'A1,A6,L6,L8,E2,E3'),
    'presentation/settings/ProfilesScreen.kt': ('档案紧密双列、容量、更换预览和有效时间弹窗', 'A1,A2,A3,A4,A5,L3,L4,L5,L7,L8,E8,E11'),
    'presentation/settings/EstimateExplanationScreen.kt': ('默认完整计数与基准、按需测量/比较/预测依据及图表颜色', 'A1,A2,A3,A4,A5,L5,L8,E10'),
}
LEGACY = {}
FRAME = {
    'presentation/battery/BatteryLifecycleEffect.kt': ('生命周期订阅，无独立视觉内容', '使用处的规则'),
    'presentation/main/MainActivity.kt': ('主题、Scaffold、统一窗口信息和通知入口恢复', 'A4,A5,L1,L8,L9'),
    'presentation/nav/ABatteryNavHost.kt': ('主页/子页来源导航、历史同路由分栏及统一过渡动画', 'A5,L8,L9,E9'),
    'ui/theme/Theme.kt': ('颜色、Material 字体和形状注入', 'A1,A4,A5'),
    'ui/theme/Type.kt': ('唯一文字角色定义', 'A1,E1,E2'),
    'ui/theme/UiTokens.kt': ('唯一间距、尺寸、形状和图表几何定义', 'A1,A4,A5,E2,E4'),
    'ui/theme/Color.kt': ('深浅色调色板', 'A1'),
}
PATTERN = re.compile(r'@Composable\s+(?:@[\w.]+(?:\([^\n]*\))?\s+)*(?:(?:private|internal|public|inline|suspend)\s+)*fun\s+(?:<[^>]+>\s+)?(?:[^\s(]+\.)?(\w+)\s*\(')
RAW = re.compile(r'\b(?:fontSize|lineHeight|letterSpacing|fontFamily|fontWeight)\s*=|\b\d+(?:\.\d+)?\.(?:dp|sp)\b')
HELPERS = {'collectWhileVisible', 'formatLifeHours', 'formatLifeSpan', 'rememberAppIcon', 'profileName', 'capacitySource', 'rememberThemeDark'}


def collect():
    rows, errors = [], []
    # Path ordering follows the host filesystem; coverage order must not.
    source_order = lambda path: path.as_posix().casefold()
    sources = sorted((BASE / 'presentation').rglob('*.kt'), key=source_order) + sorted((BASE / 'ui/theme').glob('*.kt'), key=source_order)
    for path in sources:
        relative = path.relative_to(BASE).as_posix()
        text = path.read_text(encoding='utf-8')
        matches = list(PATTERN.finditer(text))
        registered = relative in MIGRATED or relative in LEGACY or relative in FRAME
        if (matches or 'Scaffold(' in text or 'TextStyle(' in text) and not registered:
            errors.append(f'{relative}: render source has no coverage recipe')
        if relative in MIGRATED:
            for number, line in enumerate(text.splitlines(), 1):
                code = line.split('//', 1)[0]
                if RAW.search(code):
                    errors.append(f'{relative}:{number}: inline type/dimension; use named roles/tokens')
            if 'TextOverflow.Ellipsis' in text or 'LocalDensity provides' in text:
                errors.append(f'{relative}: truncation or app font-scale override needs an explicit adaptation')
        recipe, adaptations = (MIGRATED | LEGACY | FRAME).get(relative, ('资源、状态或生命周期辅助，无独立绘制规则', '使用处的规则'))
        state = '已接入' if relative in MIGRATED else ('规则已映射，待后续整合' if relative in LEGACY else '框架/令牌' if relative in FRAME else '非视觉辅助')
        scopes = [(match.group(1), match.start(), matches[i + 1].start() if i + 1 < len(matches) else len(text)) for i, match in enumerate(matches)]
        if not scopes:
            scopes = [('<file>', 0, len(text))]
        for name, start, end in scopes:
            body = text[start:end]
            roles = ','.join(sorted(set(re.findall(r'AppTextStyles\.(\w+)', body))))
            spacing = ','.join(sorted(set(re.findall(r'(?:UiSpacing|UiSize|UiLayout|UiChartGeometry|UiShapes)\.(\w+)', body))))
            rows.append({'path': path.relative_to(ROOT).as_posix(), 'scope': name,
                         'line': text[:start].count('\n') + 1, 'implementation': state,
                         'text_roles': roles or 'Material/AppTextStyles 使用处继承', 'tokens': spacing or '公共组件/使用处继承',
                         'component_recipe': recipe, 'adaptation_rules': adaptations,
                         'legacy_literals': len(RAW.findall(body)) if relative in LEGACY else 0,
                         'note': '资源/状态辅助，字号取决于使用处' if name in HELPERS else ''})
    if not (BASE / 'ui/theme/Theme.kt').read_text(encoding='utf-8').count('typography = AppMaterialTypography'):
        errors.append('Material typography is not connected to the app theme')
    return rows, errors


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--write-coverage', action='store_true')
    args = parser.parse_args()
    rows, errors = collect()
    if errors:
        for error in errors:
            print(error, file=sys.stderr)
        return 1
    if args.write_coverage:
        with COVERAGE.open('w', encoding='utf-8-sig', newline='') as output:
            writer = csv.DictWriter(output, fieldnames=list(rows[0]))
            writer.writeheader()
            writer.writerows(rows)
    else:
        with COVERAGE.open(encoding='utf-8-sig', newline='') as source:
            existing = list(csv.DictReader(source))
        expected = [{key: str(value) for key, value in row.items()} for row in rows]
        if existing != expected:
            print('UI coverage map is stale; review changes and run --write-coverage', file=sys.stderr)
            return 1
    print(f'UI rules OK: {len(MIGRATED)} migrated files, {len(rows)} coverage entries, {len(LEGACY)} legacy sources')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
