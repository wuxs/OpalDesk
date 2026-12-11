# 小米 HyperOS 平板实体键盘触控板手势调研

调研日期：2026-12-11。范围：实体键盘配套的触控板（Pogo Pin、磁吸、蓝牙等连接方式），**不把平板触摸屏、手机全面屏手势、小米 Windows 笔记本触控板混为一谈**。本文只调查公开第一方资料，未连接或操作目标设备，未测试其实际 ROM、键盘、外接屏或 Kasm 会话。

## 1. 核心结论与证据等级

- **HyperOS 4 直接证据有限。** [小米澎湃OS 4 官网][X1] 已明确展示 HyperOS 4 和 Beta 推送计划，但此次可读取的页面没有平板实体触控板的完整手势表，也未说明工作台或外接屏的触控板映射。因此下文不把旧款产品说明或 Android 源码冒充 HyperOS 4 的官方承诺。
- 小米在 Pad 6S Pro、7/7 Pro、8/8 Pro 配套触控键盘上公开了高度一致的导航手势：**双指从触控板边缘内滑返回；三指上滑回桌面、上滑停顿最近任务、下滑截屏、横滑切换应用**；8 系列还明确列出双指轻点调出上下文菜单。[X2] [X3] [X4] 这是最值得优先实测的 HyperOS 4 候选手势。
- Android 17 AOSP 有独立的触控板设置、三指轻点动作选项、三/四指系统手势及外接显示桌面机制。但它是平台能力，并不是小米 ROM 的配置清单。[A2] [A3] [A4] [A5] [A6]
- 公开资料尚不足以证明 HyperOS 4 支持三指拖移、四指轻点、四指切换工作区、手势逐项自由绑定、捏合缩放及外接屏专属手势。**未查到证据 ≠ 不支持**。这些属于待验证项。

| 标记 | 含义 |
|---|---|
| H4 | 明确指向 HyperOS 4 的小米官方资料 |
| X | 小米官方产品/支持/早期指南，限定所列硬件及当时文档；可作候选，不保证 HyperOS 4 |
| A | Android/AOSP 平台或 API 证据，OEM 可能修改、关闭、未暴露入口 |
| M | Apple 官方 macOS 功能，仅作体验对照 |
| ? | 本轮未找到对应可靠第一方证据或需要设备实测 |

## 2. 小米实体触控板手势矩阵

下表是已核查的官方文字及其证据边界，不是 HyperOS 4 实测表。方向描述为**手指在实体触控板上的移动方向**；“边缘”需区分触控板物理边缘与屏幕上的光标位置。

| 指数 | 手势 | 官方小米资料 / 候选动作 | AOSP 参考与验证重点 | HyperOS 4 |
|---|---|---|---|---|
| 单指 | 移动 | Pad 7 Focus Keyboard 描述改进的光标移动算法 [X3] | 移动指针 [A1] | 待确认具体行为 |
| 单指 | 轻点、不按下 | Pad 6S Pro 支持 tap-to-click，建议在触控板中央轻点 [X5] | Tap to click 开关 [A2] [A3] | 待确认开关/默认值 |
| 单指 | 机械按下、释放 | 6S Pro/7/8 配套键盘有机械触控板，6S Pro 还称点击可唤醒屏幕 [X2] [X3] [X4] [X7] | 主键点击；应用按钮状态与指针移动 [A1] [A7] | 待确认 |
| 单指 | 按住主键再滑动 | 未找到小米平板该动作的独立官方手势条目 | 按住按钮拖内容 [A1] | 待确认 |
| 单指 | 双击、双击后二次接触拖移 | 未找到小米平板该动作的具体说明 | Tap and drag：双击后拖移物体 [A2] [A3] | 待确认 |
| 单指 | 长按/轻点并停顿 | 未找到小米平板触控板固定动作说明 | 不应默认等价于右键或屏幕长按 | ? |
| 双指 | 轻点 | Pad 8/8 Pro Focus Keyboard：Show context menu；Pad 8 Pro 产品页：双指右键 [X4] [X9] | 次键 / 上下文菜单，检查是否为真实次键事件 [A7] | 待确认 |
| 双指 | 物理按下 | 小米资料中的双指右键不应直接推断任何按压位置均支持 | 需与双指轻点、右下角机械按压分开测试 [A2] [A3] | ? |
| 双指 | 上下滑动 | 未找到小米平板独立的普通纵向滚动说明；桌面下滑是有明确条件的特殊手势（下行另列） | 平移/滚动；Android 事件有滚动轴 [A1] [A7] | 待确认普通应用中的滚动 |
| 双指 | 左右滑动（触控板中部） | 未找到小米平板普通横向滚动独立说明 | 横向滚动/平移 [A1] [A7] | 待确认；不要与边缘返回混淆 |
| 双指 | 从触控板左边或右边向内滑动 | 返回上一级（Go back / Previous screen），6S Pro、7、8 系列 [X2] [X3] [X4] | AOSP 教程中返回用三指横滑，说明 OEM 映射可能不同 [A4] | X 候选 |
| 双指 | 主屏幕下滑 | Pad 7/8 键盘页面脚注：**仅系统桌面**，光标在左侧打开通知，在右侧打开控制中心 [X3] [X4] | 不应把此脚注推广成任何 App 下滑的行为 | X 候选 |
| 双指 | 捏合/张开 | 未找到小米平板实体触控板的明确说明 | Android 有 pinch scale 轴及间接多点手势识别 [A1] [A7]；App 是否处理另测 | ? |
| 双指 | 旋转、双指双击智能缩放 | 未找到小米平板明确说明 | 平台文档的间接手势包含旋转概念；不保证现代实现/应用支持或 Apple 式智能缩放 [A1] | ? |
| 三指 | 轻点 | 未找到小米平板自定义或中键的明确说明 | AOSP 三指轻点可选中键或系统动作 [A2] [A3] [A5] | ? |
| 三指 | 上滑 | 返回主屏幕，6S Pro、7、8 系列 [X2] [X3] [X4] | AOSP 教程存在 Home/最近任务新版与旧版路径 [A4] | X 候选 |
| 三指 | 上滑并停顿 | 最近任务（Recents），6S Pro、7、8 系列 [X2] [X3] [X4] | AOSP 旧版教程同类；新版教程上滑为最近任务 [A4] | X 候选 |
| 三指 | 下滑 | 截屏，6S Pro、7、8 系列及 2024 通用平板指南 [X2] [X3] [X4] [X8] | 勿误认成 macOS App Exposé 或其他平台的通知手势 | X 候选 |
| 三指 | 左/右滑 | 切换 App，6S Pro、7、8 系列 [X2] [X3] [X4] | AOSP 教程三指横滑为返回；四指右滑为切换 App [A4] | X 候选 |
| 三指 | 三指拖移物体/选文本/窗口 | 未找到直接证据；不能从三指横滑切换 App 推断支持拖移 | 系统导航手势可能优先于内容拖动 [A4] [A6] | ? |
| 四指 | 横滑 | 小米平板实体触控板暂无直接证据 | Android 17 AOSP 教程明确四指右滑切换 App [A4]（不等于切换独立桌面） | ? |
| 四指 | 上/下滑、轻点、拖移、拇指加三指捏合 | 未找到直接证据 | 平台能识别三/四指系统滑动不代表这些特定组合各有动作 [A6] | ? |

### 2.1 设备与测试条件

- 2024 年小米《HyperOS User Guide for Tablets》封面及正文第 1 页明确为通用指南，正文第 20 页（PDF 第 24 页）Using a keyboard 指出不同机型支持的键盘不同。其措辞为 “you can customize shortcuts, set up keyboard layouts, change the cursor style, etc.”，并明确键盘 touch pad 三指下滑截图。[X8]
- 两个容易混淆的限制来自 Pad 6S Pro 官方 FAQ：物理触控板边缘做防误触，推荐单指在中央轻点 [X5]；**屏幕光标位于屏幕边缘时**系统会屏蔽触控板手势，官方建议光标移向屏幕中央 [X6]。这是特定机型说明，不应全局推断，但在工作台和双屏测试时应排除变量。
- 目标设备近期掌握的 API 级别及三指硬件输入能力只能作为测试前提：硬件能同时报告三个触点，不代表软件把三指识别为拖移，不代表四指硬件不支持，也不意味着 App 收得到全部原始触点。未在本次调研中重新验证。

## 3. 配置能力：小米已知入口与 Android 17 参考

### 3.1 小米公开资料

- 2024 通用指南仅保证所述范围内可自定义快捷键、布局、光标样式，并没有说可任意修改触控板手势，也没有逐项设置路径。[X8]
- Redmi Pad SE 8.7 官方 FAQ（此型号专用）给了入口 `Settings > Additional settings > Languages and input > Keyboard, mouse, and track pad`，包含屏幕键盘、键盘快捷键列表、修饰键、指针速度。[X10] 可在 HyperOS 4 本机设置搜索“键盘”“鼠标”“触控板”“光标”“手势”等词寻找相应设置；不能保证菜单名称、路径或选项完全一致。
- Pad 8 系列产品写有机械触控板及快捷手势，但不承诺重新绑定这些手势。[X4] [X9]

### 3.2 Android 17 AOSP：设置实现与动作选择

直接读取 `android17-release` 分支的 Settings XML 和代码，比仅依赖搜索摘要更可靠。这些都属于 A，而非 H4：

| AOSP 选项/实现 | 含义与限制 |
|---|---|
| `trackpad_tap_to_click` / `touchpad_tap_to_click` | 轻点单击开关 |
| `touchpad_reverse_scrolling` | 反转滚动方向 |
| `touchpad_bottom_right_tap` | 右下角按压触发次键 |
| `touchpad_tap_dragging` | 单指双击后拖移，不是三指拖移 |
| `touchpad_pointer_speed` | 指针速度滑条 |
| `touchpad_acceleration` | 指针加速，快移手指时指针移动更远 |
| `three_finger_tap` | 三指轻点动作选择 |
| `action_corners` | 屏幕角落快捷动作入口（不是触控板物理角落，也不是四指手势） |
| `pointer_and_touchpad` | 光标和触控板辅助功能 |
| `touchpad_touch_gesture` | 手势教程 |

以上真实入口来自 Settings 的 `res/xml/touchpad_settings.xml`、`res/values/strings.xml` [A2] [A3]；触控板设置页面会根据设备连接状态决定是否可搜索/提前关闭 [A11]。其中虽然字符串资源也包含 “Customize individual touchpad navigation gestures”，已检查的 `touchpad_settings.xml` 并无逐项重映射滑动方向的入口，故不能仅凭该文案声称任意滑动手势可自定义。

三指轻点的 `TouchpadThreeFingerTapUtils` 映射 [A5]：

- `middle_click` → 未指定系统快捷动作（以中键为默认语义）；
- `launch_gemini` → 启动默认助手；
- `go_home` / `go_back` / `recent_apps` → 主屏幕/返回/最近任务；
- `launch_app` → 选择 App，部分入口受 `threeFingerTapAppLaunch()` 等 feature flag 控制。

AOSP 的另一个开关是 `Use 3- or 4-finger gestures`（光标和触控板辅助功能）。2024-11-25 提交 `af66cee7e9` 明确增加触控板系统手势设置：关闭时忽略三指/四指滑动并终止正在进行的滑动，不是把原始事件交给第三方 App，也不是每个方向的独立配置；该实现有 feature flag。[A6] 不建议为了远程桌面直接修改未知 ROM 的隐藏设置。

Android 17 SystemUI 手势教程 [A4] 的原文提供两个版本的引导：

- Back: “Swipe left or right using three fingers on your touchpad”。
- Home: “Swipe up with three fingers on your touchpad”；新版教学则先三指上滑最近任务，再次上滑主屏幕。
- Recents: “Swipe up and hold using three fingers on your touchpad”；新版教学仅三指上滑。
- Switch apps: “Swipe right using four fingers on your touchpad”。

这说明即便同一 AOSP 分支也可能存在不同教程及交互变化。需要核实实际启用的 feature flag；不能从源码中的两种文本推出两者在同一设备同时生效。**尤其不能把 AOSP 三指横滑返回当成小米三指横滑切换 App 的同义动作。**

## 4. PC 工作台、外接显示器与手势作用范围

| 能力 | 已有第一方证据 | 结论边界 |
|---|---|---|
| 小米工作台 | 2025-03-20 更新的澎湃OS工作台模式适配指南 [X11]：状态栏切换模式、Dock、窗口化启动、当时最多 4 个 App 窗口，可拖动和调整大小，支持无极窗口 2.0 | 文档没有指定 HyperOS 4，不能把 4 个窗口作为当前系统上限；未指明三/四指触控板窗口操作 |
| 小米 HyperOS 3 工作台 | Pad 8 Pro 官方产品页 [X9] 标明 HyperOS 3、扩展 Dock 容量、PC 风格浏览器的标签拖动、悬停、右键及 40+ 键盘快捷键，部分功能需 OTA；Pad 8 FAQ [X12] 明确 HyperOS 3.0/Android 16 及支持 Workstation | PC 风格浏览器快捷键不是触控板手势映射，不代表整个操作系统或 HyperOS 4 |
| 平板有线输出 | Pad 7 FAQ [X13] 支持 USB-C 转 DP/HDMI 等输出；Pad 8 FAQ [X12] 支持 DP Alt Mode 1.2，随机线为 USB 2.0 | 能输出视频不等于独立扩展桌面，也不等于可在两屏之间用手势移动窗口 |
| 平板作为电脑第二屏 | Pad 8 Pro 产品页展示平板作为 MacBook 的无线外接显示 [X9] | 方向相反：电脑向平板扩展，不能证明平板主机向外屏扩展 |
| AOSP 桌面窗口 | 官方 Desktop windowing [A8]：Android 17 支持按 display 的资格判定；符合条件的设备可分别处于 touch-first/desktop-first，键盘加鼠标或触控板接入可触发 desktop-first，独立外屏一般 desktop-first（镜像例外） | OEM 必须支持并配置桌面模式，不能从 API 37 确定小米实际开启 |
| AOSP 屏幕拓扑 | Android 17 官方多显示实践 [A9]：拓扑管理限定光标可流转的屏幕集合；符合条件的屏幕可在镜像和承载任务之间切换 | 拓扑、指针所在屏、焦点屏、系统手势目标屏是不同概念；没有小米 H4 手势目标屏的直接证据 |

以下仍应单列为待测，而非既有功能：

1. 外接显示器是否镜像，是否独立工作台、是否两个屏幕能分别显示任务；
2. 普通模式与工作台中三指上滑/横滑/下滑，分别触发全局还是当前屏的 Home/Recents/App 切换/截屏；
3. 是否有工作台专属三/四指窗口总览、显示桌面、全屏/最大化、分屏、窗口跨屏迁移或独立工作区切换；
4. 光标在另一个屏幕、窗口焦点留在原屏时，点击、滚动、键盘、手势各自路由到何处；是否受屏幕边缘限制；
5. 外接键盘快捷键能否作为上述功能的替代入口（先查实际系统快捷键列表）。

## 5. 与 macOS 原生触控板的差异

Apple 官方的 [Mac 上使用 Multi-Touch 手势][M1]、[触控板设置][M3] 与 [开启三指拖移][M2] 可作为目标体验。手势可因 Mac/触控板型号、系统版本及用户设置而不同。

| 功能 | macOS 官方 | 小米已知（非 H4 保证） |
|---|---|---|
| 主键、次键、指针移动 | 单指轻点可设为点击，双指点/按次键 | 单指轻点 6S Pro [X5]，双指次键 Pad 8 [X4] |
| 双指滚动、滚动方向 | 自然滚动开关 | AOSP 有反向滚动设置；小米平板具体入口及默认值待查 |
| 双指缩放、旋转、智能缩放 | 捏合缩放、旋转、双指双击智能缩放 | 小米平板这三个触控板动作均未获直接证据 |
| 三指拖移 | Accessibility > Pointer Control > Trackpad Options，支持的 Force Touch 触控板可启用三指拖移 [M2] | 未获直接证据；小米三指滑动常是系统导航，勿直接照搬 |
| 三指轻点 | 查找词语/数据检测器（在相应配置下） | 小米未获直接证据；AOSP 三指轻点选项语义不同 |
| 返回页面/切换任务 | 左右滑页面；四指横滑切换桌面/全屏 App（某些版本或设置用三指） | 双指边缘内滑返回、三指横滑切换 App（非独立 Spaces） |
| Mission Control | 四指上滑（部分版本三指），窗口总览 | 三指上滑停顿最近任务；不等同完整 Mission Control |
| App Exposé | 四指下滑（部分版本三指），当前 App 所有窗口 | 三指下滑截屏，四指下滑动作未知 |
| 显示桌面 | 拇指加三指张开 | 小米四指组合未知；三指上滑回主屏幕不是临时显示桌面 |
| 触控板压力/反馈 | 有 Force Touch 的硬件支持 Force Click/触觉反馈 | 机械触控板不意味着 Force Touch，不能推定等价功能 |

更完整的 macOS 调研另见同目录 `MACOS_NATIVE_TRACKPAD_GESTURE_RESEARCH.md`。不要将 macOS 可配置项与 Xiaomi/Android 可配置项取并集并标为“原生高配触控板”。

## 6. OpalDesk / Kasm 设计建议（非现有功能声明）

### 6.1 先分清从硬件到远端的语义

```text
实体触控板 → 硬件/驱动 → Android 输入识别与系统手势
                                  ├─ 系统消费：本地主屏幕、最近任务、截屏等
                                  └─ App 收到的指针、按钮、滚动/手势、按键
                                         → OpalDesk 工作区/目标窗口 或 客户端浏览器
                                         → Kasm 会话协议 → 远端 App/桌面
```

Android 官方 `InputDevice` 文档 [A7]：触控板设备 `getSources()` 可报告 `SOURCE_MOUSE | SOURCE_TOUCHPAD`，事件的 `MotionEvent.getSource()` 通常只有 `SOURCE_MOUSE`。因此不能用单一 `SOURCE_MOUSE` 源值判定来自物理鼠标，不应用触摸屏 `pointerCount` 来反推全部触控板触点数。Android `MotionEvent` 有 `ACTION_SCROLL`、`AXIS_VSCROLL`、`AXIS_HSCROLL`，还定义 `AXIS_GESTURE_X_OFFSET/Y_OFFSET`、`AXIS_GESTURE_SCROLL_X_DISTANCE/Y_DISTANCE`、`AXIS_GESTURE_PINCH_SCALE_FACTOR`；增量轴需考虑历史样本。轴的公开定义 ≠ 当前 OEM 实际产出 ≠ 普通 App 可拿到系统保留手势。系统若已消费手势，不应假设网页/OpalDesk 能拿到完整原始接触点。

### 6.2 推荐优先级

| 优先级 | 需求 | 建议，不表示现已实现 |
|---|---|---|
| P0 | 单指指针、主键、双指次键、按住主键拖移 | 优先保证远端标准鼠标语义；根据实际事件区分按钮，不把轻点、触摸屏长按、双指次键互相混译；避免重复点击或拖移 stuck button |
| P0 | 双指纵向/横向滚动 | 验证应用可见的滚动轴、方向、连续性；只发送一次滚动，不由触摸和鼠标事件同时生成滚轮；横向滚动不足时保留常规 UI 手段 |
| P1 | 双指捏合 | 先确定发生的是 Android/浏览器本地页面缩放、OpalDesk 视图缩放，还是远端内容缩放；只有可见并可区分时才考虑转发；避免同时缩放本地和远端 |
| P1 | 三指系统快捷手势 | 优先保留 OS 已绑定的导航、切换、截屏；不要默认把三指横滑绑成远端工作区切换或三指下滑绑成远端最小化 |
| P1 | 工作台窗口动作/总览 | 在自有工作区提供明确的窗口拖动、缩放、总览、聚焦等 UI/键盘操作作为兜底；额外手势只在事件确实可见且不与系统冲突时提供可选映射 |
| P2 | 三指轻点/三指拖移/四指 | 待硬件、驱动、OEM 和 App 接收层证据充分后再设计；不强制要求四指硬件；不把 AOSP 可关闭导航误解为获准重新订阅原始手势 |
| P2 | 多屏 | 按具体事件与目标显示/窗口路由；维护独立光标位置、窗口焦点和操作上下文；不默认所有系统手势都属于指针屏 |

Kasm Workspaces 官方 1.17.0 [K1] 文档提供键盘控制（移动端软键盘入口）、IME Input Mode、缩放模式，以及 Game Mode / Pointer Lock。**文档没有承诺特殊 Xiaomi 实体触控板手势透传**。Game Mode 是相对鼠标移动模式，Pointer Lock 是浏览器范围内锁定光标，不应为了普通滚动或跨屏工作默认启用。Kasm 实际版本、客户端类型（浏览器/其他客户端）、会话类型、远端桌面及快捷键绑定均未确认：不能默认为 XFCE、GNOME、Windows 或 macOS，也不能默认某个组合键能切工作区。建议将远端快捷键设计为用户显式选择的 profile，或采用目标 App 的菜单/UI；只有实际验证远端绑定后才保存映射。OpalDesk 的方向应遵循项目 OEM-agnostic 约束，不引入对 `com.miui.*` 私有 API 的依赖。

### 6.3 验证矩阵（本次没有执行）

- 环境分组：连接键盘后的系统普通模式；系统工作台；单屏和外接屏（区分镜像/扩展）；OpalDesk 工作区；本地浏览器内 Kasm 及具体远端应用。记录实际 ROM 版本、键盘型号、显示模式、导航设置和光标位置，不把用户设备标识提交给外部服务。
- 每个环境按 §2 逐项测试，物理轻点/按下/拖移分开，三指上滑立即释放/停顿后释放分开，双指普通滑动与边缘内滑分开。先在光标和触控板中部，再测边缘；截屏注意避免敏感界面。
- 至少记录 `本机动作`、`系统是否消费`、`应用收到的 source/buttonState/action/scroll 或 gesture axis`、`OpalDesk 目标窗口`、`浏览器是否处理`、`远端响应`、`是否可从实际设置改写`。若硬件能报告多点但应用只有鼠标事件，判定为输入转换层差异，而不是 App 手势算法失效。
- Kasm 分别在文本编辑器、普通网页、横向可滚动区域、窗口标题栏及远端桌面验证主/次键、拖动和滚动；在远端实际支持且允许时再测缩放与快捷键。跨屏测试分别改变光标屏和焦点屏，记录截屏目标、任务切换目标和光标能否跨屏。
- 通过标准：不重复触发本地与远端动作；拖动结束必释放按钮；滚动方向一致；系统手势不会被未经验证的远程绑定强行覆盖；未确认的能力保持可选或不显示。

## 7. 第一方来源及访问状态

引用均为原始来源 URL（无搜索服务的跟踪参数）。小米官网/支持页面及 AOSP 是核心依据；Apple/Kasm 官方资料仅用于比较和工程建议。查询 HyperOS 4、触控板、工作台、外屏、单到四指及中文/英文同义词；此次没有找到同时明确 *HyperOS 4 + 平板实体键盘触控板 + 完整手势及配置* 的官方文档。

### 小米

| 编号 | 来源、适用范围及访问状态 |
|---|---|
| X1 | [小米澎湃OS 4 官网][X1]；H4，成功读取，展示 Beta 推送及功能限制，无目标手势表 |
| X2 | [Xiaomi Pad 6S Pro Touchpad Keyboard 产品页][X2]；成功读取五种手势，未标明系统版本 |
| X3 | [Xiaomi Pad 7 / 7 Pro Focus Keyboard 产品页][X3]；成功读取五种手势及主屏幕双指下滑脚注，未标明系统版本 |
| X4 | [Xiaomi Pad 8 / 8 Pro Focus Keyboard 产品页][X4]；成功读取六种手势（含双指上下文菜单）及主屏幕双指下滑脚注，配件页面未标明系统版本 |
| X5 | [Pad 6S Pro 触控板边缘防误触 FAQ][X5]；成功读取，支持中央轻点 |
| X6 | [Pad 6S Pro 屏幕光标边缘手势限制 FAQ][X6]；成功读取 |
| X7 | [Pad 6S Pro Touchpad Keyboard 功能 FAQ][X7]；成功读取，机械按压及全面屏手势 |
| X8 | [HyperOS User Guide for Tablets（PDF 第 24 页 / 正文第 20 页）][X8]；WebFetch 未能解析 PDF 文本，但获得官方二进制，使用 `pdftotext` 成功核查第 5、24 页，PDF 元数据创建/修改均 2024-05-21；通用旧指南 |
| X9 | [Xiaomi Pad 8 Pro 产品页][X9]；成功读取，明确 HyperOS 3、工作台改进及双指右键，平板作为 MacBook 外接屏 |
| X10 | [Redmi Pad SE 8.7 键盘、鼠标和触控板设置 FAQ][X10]；成功读取，型号限定 |
| X11 | [小米开发者平台：工作台模式适配指南][X11]；成功读取，2025-03-20 更新，未明确 HyperOS 4 |
| X12 | [Xiaomi Pad 8 FAQ][X12]；成功读取，首批 HyperOS 3.0/Android 16，DP Alt Mode 1.2 及 Workstation |
| X13 | [Xiaomi Pad 7 有线投屏兼容性 FAQ][X13]；成功读取，确认输出，未说明镜像/扩展 |

### Android / Apple / Kasm

| 编号 | 来源及访问状态 |
|---|---|
| A1 | [AOSP Touch devices][A1]，间接指针多点手势、设备分类；成功读取，通用架构说明，具体实现可能变化 |
| A2 | [Android 17 Settings `res/values/strings.xml`][A2]；WebFetch 截断未覆盖关键行，随后直接请求官方 Gitiles `?format=TEXT` 解码成功，约 5248–5316、5620–5629 行 |
| A3 | [Android 17 Settings `res/xml/touchpad_settings.xml`][A3]；成功读取实际设置入口 |
| A4 | [Android 17 SystemUI `res/values/strings.xml`][A4]；直接请求官方 Gitiles `?format=TEXT` 解码成功，约 4689–4755 及 4785–4813 行 |
| A5 | [Android 17 `TouchpadThreeFingerTapUtils.java`][A5] 与 [动作控制器][A5b]；成功读取选项映射和部分 feature flag |
| A6 | [AOSP `af66cee7e9` touchpad system gesture setting][A6]；成功读取 2024-11-25 提交与测试，系统滑动开关的引入 |
| A7 | [Android InputDevice API][A7]、[MotionEvent API][A7b]；成功读取设备来源与事件轴 |
| A8 | [AOSP Desktop windowing][A8]；成功读取，区分桌面模式及 Android 17 按屏资格判定 |
| A9 | [AOSP 多显示推荐实践][A9]；成功读取，Android 17 display topology/内容模式切换 |
| A11 | [Android 17 `TouchpadSettingFragment.java`][A11]；成功读取，连接条件和设置页面选择 |
| M1 | [Apple Mac Multi-Touch 手势][M1]；成功读取 |
| M2 | [Apple 三指拖移][M2]；成功读取 |
| M3 | [Apple 触控板设置][M3]；成功读取 |
| K1 | [Kasm Workspaces 1.17.0 Control Panel][K1]；成功读取，版本限定 |

其他访问边界：初次尝试的 `https://source.android.com/docs/core/display/multi_display/desktop-mode` 和 `https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/res/xml/touchpad_three_finger_tap.xml` 返回 404，未将它们作为证据，改用 A8、A5 等可访问官方来源。辅助搜索服务 ddgs-search 和 tavily 连接失败，本次使用 WebSearch/WebFetch 和官方 Gitiles/PDF 文本抽取继续；未引用第三方评测、论坛帖子、非官方 ROM/模拟器作为 HyperOS 4 证据。

[X1]: https://hyperos.mi.com/
[X2]: https://www.mi.com/global/product/xiaomi-pad-6s-pro-touchpad-keyboard/
[X3]: https://www.mi.com/global/product/xiaomi-pad-7-7-pro-focus-keyboard/
[X4]: https://www.mi.com/global/product/xiaomi-pad-8-8-pro-focus-keyboard/
[X5]: https://www.mi.com/global/support/faq/details/KA-483140/
[X6]: https://www.mi.com/my/support/faq/details/KA-171268/
[X7]: https://www.mi.com/uk/support/faq/details/KA-165074/
[X8]: https://gl123.alsgp0.mi-fds.com/gl123/Generic%20User%20Guide%20for%20HyperOS%20for%20PAD/HyperOS%20User%20Guide%20for%20Tablets.pdf#page=24
[X9]: https://www.mi.com/global/product/xiaomi-pad-8-pro/
[X10]: https://www.mi.com/ph/support/faq/details/KA-492703/
[X11]: https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2034
[X12]: https://www.mi.com/my/support/faq/details/KA-667473/
[X13]: https://www.mi.com/uk/support/faq/details/KA-541817/
[A1]: https://source.android.com/docs/core/interaction/input/touch-devices
[A2]: https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/res/values/strings.xml
[A3]: https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/res/xml/touchpad_settings.xml
[A4]: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/packages/SystemUI/res/values/strings.xml
[A5]: https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/src/com/android/settings/inputmethod/TouchpadThreeFingerTapUtils.java
[A5b]: https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/src/com/android/settings/inputmethod/TouchpadThreeFingerTapActionPreferenceController.java
[A6]: https://android.googlesource.com/platform/frameworks/native/+/af66cee7e9%5E%21/
[A7]: https://developer.android.com/reference/android/view/InputDevice
[A7b]: https://developer.android.com/reference/android/view/MotionEvent
[A8]: https://source.android.com/docs/core/display/desktop-windowing
[A9]: https://source.android.com/docs/core/display/multi_display/recommended-practices
[A11]: https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/src/com/android/settings/inputmethod/TouchpadSettingFragment.java
[M1]: https://support.apple.com/en-us/102482
[M2]: https://support.apple.com/en-us/102341
[M3]: https://support.apple.com/guide/mac-help/change-trackpad-settings-mchlp1226/mac
[K1]: https://kasmweb.com/docs/1.17.0/user_guide/control_panel.html
