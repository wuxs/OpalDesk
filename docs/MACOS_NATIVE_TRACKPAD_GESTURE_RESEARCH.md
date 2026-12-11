# macOS 原生触控板手势调研（Kasm 远程桌面设计参考）

调研报告 · 2026-12-11 · 非实现方案

## 1. 目标与范围

本报告调研 **macOS 系统自带的触控板操作**，包括内置 Multi-Touch / Force Touch 触控板和外接 Apple Magic Trackpad，不是 OpalDesk macOS 客户端的现有功能清单，也不是 Kasm 已实现的功能或待实施承诺。

以 Apple Support 文章 [S1] 和 Mac 使用手册的触控板设置 [S2–S5] 为基准，补充基础指针操作、无障碍拖移、Force Touch、桌面与窗口管理、应用内操作和无障碍专用手势。范围是系统公开文档所定义的通用手势；不穷举每个 App 自定义的触控板交互，也不把妙控鼠标、触屏、iPadOS 手势混入清单。

**证据口径**：

- **标准操作**：Apple 明确描述的正常操作方式，但不因此断言其开关在新装 macOS 上必然打开。
- **可配置**：有系统设置的开关或手势选择项。主文档未给出开箱时的开关状态或下拉选项中默认选中的值。
- **需启用**：Apple 明确要求打开某项设置，或要求选定对应手势/拖移模式。它不是可无条件假定存在的功能。
- **明确默认**：只有 Apple 原文明确使用 default 等措辞时才记为默认，并限定其机型、硬件和手册版本。

本次查阅的是 Apple 第一方公开网页，未操作 Mac 真机、未读取系统偏好文件，未核验全新账户的实际设置。Apple 支持文档会更新，版本固定手册与最新综述不完全一致的地方单独标记。文末提供每项来源与访问状态。

## 2. 基础指针与拖放

| 操作 | 手势 | 原生效果 | 默认/条件 | 来源 |
| --- | --- | --- | --- | --- |
| 移动光标 | 单指接触并移动 | 相对移动屏幕指针 | 标准操作；可调跟踪速度 | S2、S10 |
| 主键点按 | 按压触控板一次 | 选择、激活等，效果由目标应用决定 | 标准操作；Force Touch 的点按力度可调 | S10、S11 |
| 轻点来点按（Tap to click） | 单指轻点（不需按压） | 等效主键点按 | 可配置；须启用该设置；未证实跨机型出厂开关 | S1、S2、S10 |
| 双击 | 连续两次主键点按；启用轻点时可用连续轻点 | 例如在 Finder 中打开项目 | 标准操作；双击速度可调；不等同双指智能缩放 | S10、S12、S13 |
| 辅助点按（Secondary click） | 双指点按或轻点；也可 Control + 主键点按 | 右键/上下文菜单 | 可选择手势；轻点方式与轻点设置有关 | S1、S6、S10 |
| 普通拖放 | 保持按压并移动，释放以放下 | 移动对象、窗口、选中文字等；目标应用决定 | 标准操作；无需开启无障碍拖移；按住 Option 可在支持的场景复制而非移动 | S14 |

点按不等同轻点；双击不等同双指轻点；持续拖动不是一连串独立点击。这三个区分对远程输入语义很重要。

## 3. Apple 官方 Multi-Touch 清单（15 项）

下表逐项覆盖 [S1] 的 Trackpad gestures 小节；其中轻点、辅助点按也在上节列出，便于按操作类别阅读。Apple 允许在触控板设置中关闭手势、改变类型，并查看设备支持的手势及演示 [S1、S2、S5]。

| 序号 | 原生功能 | 手势 | 作用范围与效果 | 配置 / 限制 | 来源 |
| --- | --- | --- | --- | --- | --- |
| 1 | 轻点来点按（Tap to click） | 单指轻点 | 主键点按 | 须启用 | S1、S2 |
| 2 | 辅助点按（Secondary click） | 双指点按或轻点 | 上下文菜单 | 可选类型；另有 Control-click；历史手册有角落点按 | S1、S4、S6 |
| 3 | 智能缩放（Smart zoom） | 双指轻点两下 | 网页或 PDF 放大，再次操作恢复 | 可开关；依应用支持，不是连续缩放 | S1、S2 |
| 4 | 滚动（Scroll） | 双指上下滑动 | 滚动文档、窗口内容 | 自然滚动方向可调；可关闭滚动、惯性或调速度；横向连续滚动与翻页须区分（见下文） | S1、S2、S7 |
| 5 | 放大或缩小（Zoom in or out） | 双指捏合/展开 | 连续缩放照片、网页等内容 | 可开关；应用支持；方向文档表述见下文 | S1、S2、S3 |
| 6 | 旋转（Rotate） | 双指相对旋转 | 旋转照片等项目 | 可开关；应用支持 | S1、S2 |
| 7 | 在页面之间轻扫（Swipe between pages） | 双指左右轻扫 | 上一页/下一页，如支持的网页、文档 | 可选择类型；历史设置含三指和二/三指 | S1、S2、S4 |
| 8 | 打开通知中心（Notification Center） | 双指**从触控板右边缘向左**轻扫 | 打开 macOS 通知中心；双指向右边缘扫回可关闭 | 可配置；不是任意起点的双指左扫 | S1、S2、S9 |
| 9 | 三指拖移（Three Finger Drag） | 三指移动 | 拖动对象；结束拖移/放下 | 无障碍选项，须启用；详细结束规则与硬件见第 5 节 | S1、S7、S8 |
| 10 | 查找和数据检测器（Look up & data detectors） | 三指轻点；支持 Force Touch 时可选单指用力点按 | 查字词、日期、地址、号码、链接等 | 须选择相应手势；可配置，依应用/数据类型 | S1、S2、S11、S15 |
| 11 | 显示桌面（Show Desktop） | 拇指与另外三指展开 | 将窗口移开，显示桌面；反向捏合可恢复 | 可配置；状态相关，不是关闭应用 | S1、S2、S16 |
| 12 | App / 启动台（Apps / Launchpad） | 拇指与另外三指捏合 | 显示已安装 App | 版本名称和设置项变化见第 4 节；不是应用切换 | S1、S3、S10、S20 |
| 13 | 调度中心（Mission Control） | 三指或四指向上扫 | 当前屏幕打开窗口和空间总览；反向扫可退出 | 可改类型/关闭；具体用几指依版本和设置 | S1、S4、S16 |
| 14 | App Exposé | 三指或四指向下扫 | 当前 App 的全部窗口；向上扫返回 | 须启用 App Exposé 手势；可选类型；非所有 App 的窗口总览 | S1、S4、S16 |
| 15 | 在全屏 App 之间轻扫（Swipe between full-screen apps / Spaces） | 三指或四指左右扫 | 在桌面空间、全屏 App 间切换 | 可选择类型；不是按最近使用顺序切换 App | S1、S4、S17 |

### 容易混淆的动作

- **双指滚动与翻页**：前者是连续内容移动，后者是上一页/下一页的语义。Apple 通用手势文章仅明确用双指上下滑动描述滚动；历史设置明确提供双指左右滚动作为翻页的手势类型。此次未找到单独说明普通双指横向连续滚动（而非翻页）的系统通用条目，不能把所有双指水平移动都判为翻页。远程方案需要区分内容滚动与导航触发（设计建议，非 macOS 实现结论）。[S1、S4]
- **普通捏合缩放与智能缩放**：前者是连续比例变化，后者是网页/PDF 等特定内容的离散缩放切换。Apple 英文通用文章与中文通用文章只明确说明捏合/张开进行缩放；macOS 15、26、27 设置手册及 10.13 手册将方向文字写成 `Pinch two fingers closed to zoom in, or spread two fingers to zoom out` [S2–S4]。本报告记录该原文，不将其直接作为远程缩放正负号的规范；方向、中心与应用的实际行为仍需实测校验。
- **双指边缘滑动与普通左右扫**：通知中心要求从右边缘起手；关闭时指向右边缘。若无边缘位置数据，就不能认为与原生识别等价。[S1、S9]
- **上扫与下扫**：Mission Control 是当前显示器的窗口/空间；App Exposé 是当前应用窗口。多屏情况下 Mission Control 只显示对应屏幕的窗口与空间。[S16]
- **四指捏合与展开**：不是两种缩放内容的手势。前者打开 App 列表，后者显示桌面；已显示桌面时反向捏合用于恢复窗口。[S1、S16]

## 4. 默认、可配置选项与版本差异

### 4.1 系统设置入口

现代 macOS：Apple 菜单 → 系统设置（System Settings）→ 触控板（Trackpad）。旧版如 High Sierra 使用系统偏好设置（System Preferences）。需要内置触控板，或连接无线触控板；不同机器/触控板仅展示部分选项。[S2–S5]

| 设置分组 | Apple 手册列出的项目（macOS 26/27） | 配置能力 |
| --- | --- | --- |
| Point & Click（光标与点按） | Tracking speed、Click、Quiet Click、Force Click and haptic feedback、Look up & data detectors、Secondary click、Tap to click | 跟踪速度、点按力度、可用时的静音/触感反馈、选择查找及辅助点按方式、轻点开关 |
| Scroll & Zoom（滚动与缩放） | Natural scrolling、Zoom in or out、Smart zoom、Rotate | 内容滚动方向、缩放与旋转的开关 |
| More Gestures（更多手势） | Swipe between pages、Swipe between full-screen applications、Notification Center、Mission Control、App Exposé、Show Desktop | 选择对应手势类型或开关；版本/硬件不同 |
| Accessibility → Pointer Control → Trackpad Options（无障碍 → 指针控制 → 触控板选项） | Trackpad scrolling、Inertia、Scroll speed、Trackpad dragging、Dragging style | 滚动开关/惯性/速度，拖移开关与拖移模式；详细见第 5 节 |

来源：[S2、S3、S5、S7、S12]。自然滚动表示窗口内容随手指移动方向移动；它不是关闭滚动。[S2]

### 4.2 手势选择与历史证据

现代 macOS 15/26/27 手册主要说“选择一种手势”，没有完整列出各个下拉项；Apple 的 High Sierra 10.13 版本手册 [S4] 则明确列出如下选项，可以作为**历史上已存在**的配置能力证据，不保证现代机型每项都仍存在。

| 配置项 | Apple 10.13 手册明确列举的选项 | 现代资料补充 |
| --- | --- | --- |
| 辅助点按 | 双指点按、右下角点按、左下角点按 | S1 说明双指点按/轻点；S2/S6 确认可选方式但未枚举角落选项 |
| 查找和数据检测器 | 单指 Force Click / 三指轻点；另有独立 Look up 项使用三指轻点两下查词 | S11、S15 确认单指 Force Click 与三指轻点；独立三指双轻点项仅作为 10.13 特定选项记录，不视为当前通用手势 |
| 在页面之间轻扫 | 两指左右滚动、三指轻扫、两指或三指轻扫 | S1 给出双指轻扫；S2 确认可选手势类型 |
| 在全屏 App 之间扫动 | 三指左右 / 四指左右 | S17 明确三指或四指在空间间切换 |
| Mission Control | 三指向上 / 四指向上 | S16 操作指南写三指向上；S1 写四指并有三指版本脚注 |
| App Exposé | 三指向下 / 四指向下 | S16 确认启用后支持三指或四指 |

10.13 手册也指出可见设置取决于机型，例如只有部分电脑支持使用三指轻扫。不能把历史下拉选项当成所有现代机型的实际菜单。

### 4.3 默认状态的证据边界

| 情况 | 本次能否确认 |
| --- | --- |
| 点按、移动、普通按压拖放 | Apple 确认是标准操作；非开关状态的穷举声明 |
| 轻点来点按 | Apple 确认必须开启对应设置；不能仅凭 `enable` 推导所有 Mac 出厂一律关闭 |
| 三指拖移 | Apple 明确要求在无障碍中启用拖移并选 Three Finger Drag；不是无条件可用的默认操作 |
| App Exposé | Apple 指南明确写“如果在 Trackpad 设置中打开 App Exposé”，但没有给出跨机型开箱开关 |
|查找和数据检测器（Force Touch） | Apple Mac Studio Essentials（2023/macOS 13.4）的 Magic Trackpad 页将 `Force Click with one finger` 明称为默认，建议可改为 `Tap with three fingers` [S20]；这是该硬件指南版本的默认说明，并非所有 macOS/触控板的统一值 |
| 自然滚动、智能缩放、旋转、翻页、通知中心、显示桌面、Apps、Mission Control、全屏切换、Force Click 与触感反馈 | S1–S5 没有完整出厂开关状态以及默认手势下拉值；可配置不等于默认打开 |

**结论**：未找到 Apple 面向所有版本和机型的完整出厂默认设置矩阵。应把上述标准手势、某些指南的默认值、需要启用的模式分开；不要把 Apple 演示中的三指/四指当成全部设备的固定默认值，也不要将未经验证的默认值写成事实。

### 4.4 版本/名称变化

- **macOS High Sierra 10.13**：System Preferences；设置手册含 Launchpad 及独立的传统 Look up 选项，明确列出了多个手势下拉值。[S4]
- **macOS Sequoia 15**：System Settings；更多手势含 Launchpad，拇指加三指捏合显示启动台。[S3]
- **macOS Tahoe 26 和 Apple 当前 macOS 27 版手册**：三大分组仍在；More Gestures 表不再列 Launchpad/Apps。[S2]。这不意味着手势不存在：2026-11-20 更新的 Apple 通用文章把该手势称为 Apps；当前 MacBook Air 硬件指南还描述四指或五指捏合打开 Spotlight 中的 Apps 界面 [S1、S10]。这是文档层面的名称/描述变化，不能由此推断每台 Mac 都支持五指、或 Apps 手势一定可配置/一定开启。
- **三/四指差异**：Apple 通用文章在 Mission Control、App Exposé、全屏切换的四指图示旁标有脚注，某些 macOS 版本使用三指；同时 Mac 使用手册明确三指或四指选项（Mission Control 专页用三指向上描述）。这些是互补资料，不是四指替换三指的明确版本时间线。[S1、S4、S16、S17]

## 5. 无障碍拖移、滚动及硬件限制

### 5.1 拖移的三种可选模式

Apple 路径：[S7、S8] Apple 菜单 → 系统设置/偏好设置 → 无障碍（Accessibility）→ 指针控制（Pointer Control；旧版 Mouse & Trackpad）→ 触控板选项（Trackpad Options）→ 开启 Use trackpad for dragging（旧名 Enable dragging）→ 选择拖移样式。

| 模式 | 开始和持续 | 结束规则（Apple Pointer Control 手册） |
| --- | --- | --- |
| Without Drag Lock（不使用拖移锁定） | 单指轻点两下，第二下不抬指，移动项目 | 抬指后结束；允许短暂延续，以便到触控板边缘时调整手指位置；再轻点一次立即停止 |
| With Drag Lock（使用拖移锁定） | 单指轻点两下，第二下不抬指，移动项目 | 抬指后仍保持拖移；再轻点一次结束 |
| Three Finger Drag（三指拖移） | 三指直接移动项目 | S7 的设置手册写抬起三指时结束拖移；S1 的通用文章写拖移后点按或轻点以放下。两种表述不同，未验证实际时间阈值/抬指后是否仍保留短暂拖移状态 |

**硬件限定**：三指拖移专题 [S8] 明文称它是支持 Force Touch 的触控板的一项选项。该文未枚举旧款非 Force Touch 硬件/旧版系统的例外，因此不对旧硬件历史行为下绝对结论，也不把所有 Multi-Touch 设备等同为支持三指拖移。单指物理按压拖放并不依赖该无障碍模式。[S14]

**冲突关注点（设计推论）**：三指拖移、三指翻页、三指切换空间、三指 Mission Control/App Exposé 都可能占用相同手指数；启用后如何自动调整其他选项，Apple 已查阅页面没有给出完整规则，须按实际系统设置测试。不可同时无条件绑定这些动作。

### 5.2 滚动与其他指针设置

- Use trackpad for scrolling：可关闭触控板滚动；并非只能改变滚动方向。
- Use inertia when scrolling：开启时抬指后滚动逐步减速，关闭时立即停止。
- Scroll speed、Double-click speed：可调整滚动速度和双击判定速度。
- Pointer Control 中还可在连接鼠标或无线触控板时忽略内置触控板；Mouse Keys 启用时也有忽略内置触控板的设置。Apple 提醒第三方鼠标驱动可能影响前一选项的工作。
- 支持弹簧式展开（Spring-loading）及速度配置（拖动物品悬停时打开目标）；不是多指手势。

来源：[S7、S12]。手册没有量化消抖、滚动摩擦或手势识别的具体时间、距离参数。

## 6. Force Touch：压力点按不是普通轻点

### 6.1 硬件和触发条件

Force Touch 触控板用压力传感器区分力度并提供触感反馈。先点按，再继续压下直至感到第二次更深的点按，才是 **Force Click（用力点按）**。系统设置的 Point & Click 中存在 `Force Click and haptic feedback` 即可识别对应能力；非 Force Touch 触控板采用机械点按，不提供该触感反馈。Force Touch 触控板断电时也不会产生实际点按/触感反馈。[S11]

| 硬件 | Apple 已证实的支持条件 |
| --- | --- |
| 内置 Multi-Touch 触控板、Magic Trackpad | Apple 通用多点触控手势的硬件前提 [S1]；可用选项因机型不同 [S2] |
| Force Touch 内置触控板、可充电 Magic Trackpad | Apple 说明大多数现代 Mac 笔记本和可充电的 Magic Trackpad 有 Force Touch [S11]；不代表所有历史设备都有 |
| Magic Trackpad（Lightning，可充电型号） | Force Touch、Multi-Touch；Apple 技术规格列 OS X 10.11 或以上及 Bluetooth [S19] |
| Magic Trackpad（USB-C 型号） | Force Touch、Multi-Touch；Apple 技术规格明确 macOS 15.1 或以上 [S18] |

这里的最低版本是对应硬件规格的系统要求，不等于第 3 节全部手势的最低版本保证。

### 6.2 Apple 列出的 Force Click 用途及替代动作

| 用途 | 用力点按 | 不依赖压力的 Apple 替代方式 |
| --- | --- | --- |
| 查找文本 | 用力点按文字显示词典等来源的信息 | 选定三指轻点手势；或 Control-click 后选 Look Up |
| 数据检测 | 日期、号码、地址、航班号、快递单号、URL 等显示信息弹窗 | 选定三指轻点；或使用检测框出现的箭头（如有） |
| Quick Look 快速查看 | 对 Finder 文件用力点按，预览内容 | 三指轻点（对应设置）；或选中文件后按 Space |
| 重命名 | 对 Finder 文件名称用力点按，编辑名称 | 选中文件后按 Return |
| App Exposé | 对 Dock 的 App 图标用力点按，显示该 App 的窗口 | 点按并保持，或 Control-click，选择 Show All Windows |
| 地图标记 | 对 Maps 地图位置用力点按放置图钉 | 点按并保持，或 Control-click 后选 Mark Location |
| 媒体可变速度 | 对支持快进/快退的媒体控制调整点按压力 | 某些 App 支持多次点按控制按钮 |
| 触感反馈 | 某些应用中对象对齐等动作提供触觉提示 | 非 Force Touch 轨迹不能原生提供同等触感反馈 |

来源：[S11]。查找/数据检测的单指 Force Click 和三指轻点各自需要在 Look up & data detectors 中选中对应手势。Force Click 的作用取决于光标所在对象和应用；它不是全局固定的“第三鼠标键”。

## 7. 其他系统原生无障碍手势（独立模式）

这些属于 macOS 原生功能，但不应混作常规桌面手势表默认绑定。

### 7.1 屏幕缩放（Accessibility Zoom）

Apple 菜单 → 系统设置 → 无障碍 → Zoom（缩放）：

| 功能 | 启用后动作 | 区别 |
| --- | --- | --- |
| Use trackpad gesture to zoom | 三指双轻点切换放大/缩小；三指双轻点后拖动连续缩放 | 缩放整个屏幕或配置的放大区域，不是普通双指内容缩放 |
| Use scroll gesture with modifier keys to zoom | 按住选定的 Control / Option / Command 并滚动 | 修饰键可选；Apple 未给出固定默认键 |
| Use keyboard shortcuts to zoom | Option-Command-8 切换；Option-Command-加号或减号渐变缩放 | 需启用该快捷键选项 |

来源：[S21、S22]。

### 7.2 VoiceOver 触控板控制

启用 VoiceOver 后，按住 VO（默认 Control+Option 或 Caps Lock）并用双指顺时针旋转打开触控板控制，逆时针旋转关闭。此时普通触控板行为发生变化；Apple 明确指出普通鼠标按钮不能单独使用（需修饰键）。下表汇总 Apple VoiceOver 标准触控板手势，不是普通手势模式。[S23、S24]

| 类别 | 标准操作 |
| --- | --- |
| 基本探索 | 单指接触、轻点、拖移以听取项目；单指左右快速轻扫切换项目；双轻点或分指轻点选择项目；三轻点描述当前项目 |
| 分组与控件 | 双指向右/左轻扫进入/退出交互；单指上下轻扫调整滑块等；双指来回擦动关闭菜单/执行退出动作 |
| 导航 | 三指任意方向轻扫滚动；三指上下轻扫翻页；双指双轻点触控板下/上/左/右边缘分别访问 Dock、菜单栏、应用选择器、窗口选择器；Control + 触摸切换区域，Shift + 拖移锁直线 |
| 朗读 | 双指上下轻扫从开头/当前位置朗读；双指轻点暂停/恢复；三指轻点朗读可见页面；Command + 拖移改变朗读粒度 |
| 转子（Rotor） | 双指旋转切换转子设置；单指上下轻扫切换转子项目 |
| 其他 | 三指双轻点静音/恢复 VoiceOver；三指三轻点切换屏幕幕帘 |

Apple 说明标准手势不能改变，但可以为额外的手势分配 VoiceOver 命令。没有开启该模式时，不应执行上述专用命令；若远程客户端面向无障碍用户，应考虑本地辅助功能可能已改变手势含义。[S23、S24]

## 8. macOS 官方快捷键参考（不是 Linux 绑定）

下列仅是 Apple 文档中的等价或近似语义。键盘、地区布局以及用户自定义设置可能不同；尤其 Fn/功能键和 Mission Control 键不能视为所有设备的统一键位。[S13、S16、S17、S25]

| 手势语义 | Apple 官方替代操作或快捷键 | 边界 |
| --- | --- | --- |
| 辅助点按 | Control + 主键点按 | 仍是指针操作，而非通用纯键盘右键 |
| Mission Control | Mission Control 键，或 Control-↑ | 窗口与空间总览 |
| App Exposé | Control-↓ | 当前 App 所有窗口 |
| 显示/恢复桌面 | Command-Mission Control；Fn-H 或 Fn-F11 | 显示桌面 |
| 左右 Spaces / 全屏 App | Control-← 或 Control-→ | 切换桌面空间，而非 App 最近使用序列 |
| 切换应用（区别于 Spaces） | Command-Tab | 最近使用的下一个 App，是另一种系统功能 |
| 当前 App 内窗口轮换 | Command-` | 区别于 App Exposé 的窗口总览 |
| 历史后退/前进 | Safari Command-[ / Command-]；Finder 同组合用于前/后一文件夹 | 应用语义；不保证其他 App 支持 |
| 网页缩放 | Safari Command-加号 / Command-减号 | 内容缩放的近似替代，不提供手指位置或连续比例，也不等同 Smart Zoom |
| 查词 | Control-Command-D | 所选单词释义；不覆盖所有数据检测操作 |
| Finder 快速查看 | Space（选中文件） | 文件预览 |
| Finder 重命名 | Return（选中文件） | 文件名编辑 |
| Apps / Launchpad | Apple 通用快捷键页未提供已核实的统一一对一键；Command-Space 打开 Spotlight，语义相关但不同 | 不强行等同 |
| 通知中心 | 点菜单栏日期与时间（再次点可关闭） | 本次未核实 Apple 文档有通用默认快捷键，不能用 Control Center 等名称替代 |

来源：S6、S9、S11、S13、S16、S17、S25。不要把上述 Control/Command 组合直接套用到 Kasm 的 Linux 桌面，也不要把“可通过快捷键触发”当作“远程能够捕获原始手势”的证据。

## 9. 对后续 Kasm 远程桌面手势设计的启发（非实现定义）

| 手势层次 | 可参考的原生语义 | 后续需确认的事项 |
| --- | --- | --- |
| 基础指针 | 单指移动、主键/辅助点按、双击、拖放 | 保持按下、移动、释放、取消等完整语义；轻点与实体点按区分 |
| 连续交互 | 滚动、惯性、捏合缩放、旋转 | 方向、速度、缩放比例/中心、旋转角、滚动与换页冲突；由远端应用支持决定 |
| 离散应用命令 | 双指翻页、智能缩放、查找 | 支持按应用映射，避免将所有水平扫当作浏览器后退 |
| 离散系统命令 | Mission Control、App Exposé、Spaces、显示桌面、App 列表、通知中心 | 为目标 Linux 桌面环境单独建立动作映射；明确本地/远程手势归属、手指数与触发边界；无边缘信息时不宣称可原样复制通知中心手势 |
| 替代和辅助操作 | 三指拖移、拖移锁定、屏幕 Zoom、VoiceOver、Force Click 替代方式 | 可配置且允许互斥；压力/触觉不是普通触摸数据必然拥有的能力；应保留非压力输入的可用替代路径 |

这些是从 macOS 语义出发的设计参考，不是 Kasm、Linux、浏览器或 OpalDesk 的能力验证。本轮不选择实际键位、识别阈值、输入协议或实现路径；后续需要确认本地平台与客户端能取得的手指数、接触位置、压力、连续变化、系统截获情况，以及远端 Linux 桌面环境/应用的实际动作支持，再做映射和测试。特别是三指拖移与三指系统扫动、四指/五指应用启动、屏幕 Zoom 与 VoiceOver 等重叠手势，不可简单生搬硬套。

## 10. 来源与核实状态

查阅日期均为 2026-12-11。以下均为 Apple 自有域名的公开资料；链接为原始 URL，不是第三方转述。表中“已读”表示获取到页面正文（WebFetch 或 HTTP 提取）；“直接 HTTP 200”表示另用普通 HTTP 客户端取得正文复核，“HTTP 429”表示该访问方式被限流，不能称其为成功的直接访问。

| ID | Apple 官方来源 | 查阅状态 / 用途 |
| --- | --- | --- |
| S1 | [Use Multi-Touch gestures on Mac](https://support.apple.com/en-us/102482) · [中文：在 Mac 上使用多点触控手势](https://support.apple.com/zh-cn/102482) | 已读，中英文；英文直接 HTTP 200，发布日期 2026-11-20；15 项、两条脚注 |
| S2 | [Change Trackpad settings on Mac：macOS Tahoe 26](https://support.apple.com/guide/mac-help/change-trackpad-settings-mchlp1226/26/mac/26) · [macOS 27](https://support.apple.com/en-us/guide/mac-help/change-trackpad-settings-mchlp1226/27/mac/27) · [当前版本入口](https://support.apple.com/guide/mac-help/change-trackpad-settings-mchlp1226/mac) | 已读；26 版直接 HTTP 200；设置项、设备差异 |
| S3 | [Change Trackpad settings on Mac：macOS Sequoia 15](https://support.apple.com/guide/mac-help/change-trackpad-settings-mchlp1226/15.0/mac/15.0) | 已读，直接 HTTP 200；Launchpad |
| S4 | [Change how your trackpad works with Mac：High Sierra 10.13](https://support.apple.com/guide/mac-help/change-the-way-your-trackpad-works-mchlp1226/10.13/mac/10.13) | 已读，直接 HTTP 200（旧标题 URL 重定向至此）；明确历史下拉选项 |
| S5 | [View and customize mouse or trackpad gestures on Mac（26）](https://support.apple.com/guide/mac-help/mh35869/26/mac/26) | 已读；演示、关闭、选择手势 |
| S6 | [Right-click on Mac](https://support.apple.com/guide/mac-help/right-click-mh35853/mac) | 已读；辅助点按可配置、Control-click |
| S7 | [Change Pointer Control settings for accessibility on Mac](https://support.apple.com/guide/mac-help/change-mouse-trackpad-preferences-unac899/mac) · [26 版](https://support.apple.com/guide/mac-help/change-mouse-trackpad-preferences-unac899/26/mac/26) | 已读；三种拖移样式、惯性、无障碍设置 |
| S8 | [Turn on three finger drag for your Mac trackpad](https://support.apple.com/en-us/102341) | 已读，直接 HTTP 200；发布日期 2025-12-05；设置路径与 Force Touch 条件 |
| S9 | [Use Notification Center](https://support.apple.com/guide/mac-help/get-notifications-mchl2fb1258f/mac) | 已读；打开与关闭边缘动作 |
| S10 | [MacBook Air trackpad](https://support.apple.com/en-us/guide/macbook-air/apdbb563a1bc/mac) | 已读；当前手册的基本点按、四/五指 Apps、三/四指切换 |
| S11 | [How to force click and get haptic feedback on Apple trackpads](https://support.apple.com/en-us/102309) | 已读，直接 HTTP 200；发布日期 2026-03-10；硬件、用途和替代动作 |
| S12 | [Change mouse or trackpad tracking, double-click, and scrolling speed](https://support.apple.com/guide/mac-help/change-your-mouse-or-trackpads-response-speed-mchlp1138/mac) | 已读；速度配置 |
| S13 | [Mac keyboard shortcuts](https://support.apple.com/en-us/102650) | 已读；默认/常用键盘操作文档 |
| S14 | [Drag and drop items on Mac](https://support.apple.com/guide/mac-help/drag-and-drop-items-mh35852/mac) | 已读；普通拖放及 Option 复制 |
| S15 | [Look up words on Mac](https://support.apple.com/guide/mac-help/mchl3983326c/mac) | 已读；查词的可配手势 |
| S16 | [See open windows and spaces in Mission Control](https://support.apple.com/guide/mac-help/view-open-windows-spaces-mission-control-mh35798/mac) · [Sequoia 15 版](https://support.apple.com/guide/mac-help/view-open-windows-spaces-mission-control-mh35798/15.0/mac/15.0) | 已读；Mission Control、App Exposé、显示桌面、多屏与键盘替代 |
| S17 | [Work in multiple spaces on Mac](https://support.apple.com/guide/mac-help/move-between-spaces-mh14112/mac) | 已读；三/四指与 Space 键盘切换 |
| S18 | [Magic Trackpad (USB-C) – Tech Specs](https://support.apple.com/en-us/121932) | WebFetch 已读技术规格（macOS 15.1+）；直接 HTTP 429（美国站及[爱尔兰站](https://support.apple.com/en-ie/121932)），未取得原始 HTML 复核 |
| S19 | [Magic Trackpad – Tech Specs（Lightning 接口）](https://support.apple.com/en-us/111884) | WebFetch 已读规格（OS X 10.11+）；直接 HTTP 429（美国站及[拉美站](https://support.apple.com/en-la/111884)），未取得原始 HTML 复核 |
| S20 | [Mac Studio Essentials：Magic Trackpad（2023，macOS 13.4）](https://support.apple.com/en-us/guide/mac-studio/apdea23385dd/2023/mac/13.4) | WebFetch 已读正文，确认该指南的 Force Click with one finger 默认措辞；直接 HTTP 429（美国站及[新加坡站](https://support.apple.com/en-sg/guide/mac-studio/apdea23385dd/2023/mac/13.4)），未取得原始 HTML 复核 |
| S21 | [Zoom in on your Mac screen](https://support.apple.com/guide/mac-help/zoom-in-on-your-mac-screen-mchl779716b8/mac) | 已读；三指双轻点与修饰键滚动缩放 |
| S22 | [Change Zoom settings for accessibility on Mac](https://support.apple.com/guide/mac-help/change-zoom-settings-for-accessibility-mh40579/mac) | 已读；无障碍 Zoom 配置 |
| S23 | [Standard trackpad gestures for VoiceOver on Mac](https://support.apple.com/guide/voiceover/vo27992/mac) | 已读；VoiceOver 专用手势 |
| S24 | [Use trackpad gestures to control VoiceOver on Mac](https://support.apple.com/guide/voiceover/use-trackpad-gestures-to-control-voiceover-vo28030/mac) | 已读；启用、禁用及交互规则 |
| S25 | [Keyboard and other shortcuts in Safari on Mac](https://support.apple.com/guide/safari/keyboard-and-other-shortcuts-cpsh003/mac) | 已读；Safari 导航、缩放快捷键 |

**仍待验证的问题**：所有目标版本和机型的出厂默认设置快照、现代版本完整下拉选项、三指拖移结束与手势占用冲突的细节、横向连续滚动与翻页判定、捏合缩放方向的实际行为、手势阈值及本地 OS 对 Kasm 客户端可见的事件。访问受限的规格和硬件手册已标注，未把直接请求失败说成直接查阅成功。本轮未做设备实验或代码实现。
