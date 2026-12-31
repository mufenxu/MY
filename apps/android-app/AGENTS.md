# Android App 工作与设计规范 (2026 升级版)

| 查阅主题 | 对应章节 |
| --- | --- |
| UI 设计 | §1–6 页面、视觉、无障碍、动效和按钮，§10 公共组件 |
| 交互与容错 | §7 加载、错误恢复、反馈和长列表 |
| 架构与数据 | §8–9 隐私、会话、状态归属、依赖组装和网络请求 |
| 工程验证 | §11–13 设计检查、设备回归和本机验证 |

## 1. 页面安全区与脚手架

- **系统安全区由外壳统一管理**：认证后的页面统一由 `AuthenticatedShell` 处理 `WindowInsets.safeDrawing`；页面内部**严禁再次调用 `statusBarsPadding()`**，避免产生双重顶部空白。
- **推荐统一使用标准脚手架 `AppSubPage`**：
  新增二级页面一律使用共享脚手架 `AppSubPage`（位于 `ui/components/layout/AppLayout.kt`），它已自动集成 `BackHandler`、`AppSecondaryHeader`、主题背景、大屏宽度限制（`AppTabletContentMaxWidth = 1120.dp`）、统一间距与可选下拉刷新。禁止再手写冗余的 `LazyColumn` 样板代码。
- **统一滚动规则**：
  所有主页面与二级页面仅固定顶部悬浮胶囊栏，以叠层覆盖内容，周围留白透明；首屏避让使用滚动内容内边距，禁止固定整块顶部占位。自定义 `body` 使用脚手架传入的顶部内边距。副标题、统计、筛选、课表切换和快捷指令进入内容滚动区；聊天输入框等必要操作区保留原位。`AppSubPage` 不再提供 `pinHeader` 开关，下拉刷新只作用于内容区。
- **路由与返回约束**：
  新增二级路由必须在 `parentTabForSubScreen` 登记唯一父页面；页头返回和系统返回统一调用认证导航外壳的回退方法，页面内部不得混用状态关闭与 `NavController.popBackStack()`。
- **路由注册按业务域分文件**：
  `AuthenticatedShell.kt` 只保留外壳布局、导航动作和主标签等核心路由；成组的业务路由写成 `NavGraphBuilder` 扩展放在 `ui/navigation/*Routes.kt`（现有 `CampusRoutes.kt`、`ManagementRoutes.kt`），从 `ShellRouteContext` 取 `viewModel`、`contentPadding`、导航回调等共享依赖。新增路由优先放进所属分组文件，不要再往外壳里堆 `composable(...)`；需要新的共享依赖时给 `ShellRouteContext` 加字段，并同步加入外壳里 `remember` 的键。
- **大屏与平板适配（`ui/components/layout/AdaptiveLayout.kt`）**：
  - 窗口按宽度分三档：紧凑 `< 600dp`、中等 `600–839dp`、展开 `>= 840dp`，取自 `LocalAdaptiveWindow`，按实际窗口计算，分屏与折叠屏同样生效。
  - 导航形态由外壳决定，页面不要自行判断：`AdaptiveWindowInfo.usesNavigationRail`（展开宽度且窗口高度不低于 480dp）为真时显示侧边导航轨 `AppNavigationRail`、不显示底栏，助手入口悬浮在内容区右下角；其余情况沿用底部胶囊导航（中等宽度下二级页面也保留底栏）。
  - 页面内是否分栏一律用 `useTwoPaneLayout()` 判断：它读的是扣除导航轨、安全区和最大宽度后的**内容区宽度**，并随系统字号抬高阈值。不要用 `LocalAdaptiveWindow` 的窗口宽度或 `LocalConfiguration.screenWidthDp` 决定页面分栏。
  - 三种现成骨架：列表-详情用 `AppAdaptivePanes`（阈值 `AppListDetailMinWidth`）；两块并列分区用 `AppSectionColumns`（窄时自动回落单列）；同构卡片用 `adaptiveGridColumnCount` + `appGridItems`。禁止手写 `if (宽度 > …) Row else Column`。
  - 新增路由必须在 `contentMaxWidthForRoute`（`AppRoutes.kt`）登记宽度用途：阅读 `AppReadingContentMaxWidth`(760)、表单 `AppFormContentMaxWidth`(720)、工作台 `AppWorkspaceContentMaxWidth`(1200)，未登记的回落到 `AppTabletContentMaxWidth`(1120)。归入工作台宽度的页面必须同时提供分栏或网格，不能只是单列拉宽。
  - 弹窗统一用 `AppDialog`：手机为底部弹层，中等及以上宽度居中，宽度取 `AppDialogSize`。

## 2. 视觉与材质约束

- **主题表面与背景**：
  - 当前固定采用选定的 Material 分区方案，深浅色取自 `Theme.kt` / `Color.kt`；不保留候选方案切换或演示账号入口。
  - 面板复用 `AppPanel`，使用主题实色表面、20.dp 圆角与 0 阴影，默认无描边；不要重新添加旧版顶部高光渐变。可选中的卡片传 `selected = true`，由 `AppPanel` 统一给出主色细描边与极浅主色底并暴露选中语义，业务页面不要再手写 `Surface` 用描边粗细或底色表达选中；`containerColor` / `border` 只用于开关开启、高优先这类业务状态色。
  - 卡片或弹窗内部的摘要、说明、分组字段用 `AppInsetPanel`（同在 `AppPanel.kt`）：主题实色 `surfaceContainerLow`、12.dp 圆角、无描边，语义色分区传成组状态色的实色底。不要在卡片里再套一张带描边的卡片，也不要用 `surfaceVariant.copy(alpha = …)` 这类半透明叠色手写浅底块；列表型内容把每一项做成与标题卡片并列的 `AppPanel`。
  - `Glassmorphism.kt` 保留共享接口：`glassCardColor()` 返回主题表面色，`auroraBackdrop()` 返回主题背景色；`glassPanel()` 保留细描边，加载微光仍由 `glassShimmer()` 提供。
- **顶部悬浮胶囊导航**：
  采用“迷你浮岛 + 柔性追随”：顶部 0–200dp 滚动距离连续映射收拢进度，宽高、标题与操作透明度共享同一平滑进度，最终约 186dp 宽、44dp 视觉高度；按钮保留 48dp 热区，操作渐变进入“更多”。**收拢后点「⋯」不弹浮层**：胶囊原地加宽（高 44→48dp）把操作按钮排到标题右侧、「⋯」变为「×」，所需宽度按已测操作行与「×」宽度加固定前导/标题占位计算；点「×」、点正文、返回键、再次滚动均收回，展开时用无可见点击层避免穿透正文。固定首屏内容内边距，不随收缩改变。搜索输入栏保留展开。
  主页面与二级页面统一使用 `AppSecondaryHeader` / `AppTopBarSurface`，标题单行省略，说明放在栏外；搜索输入嵌入同一胶囊表面。保留原有返回与业务操作，触控区至少 48dp，深浅色跟随主题。
  顶部与底部胶囊复用 `NavigationGlass`。Android 13+ 保留背景中心细节，在胶囊边缘折射和色散；Android 12 / 12L 使用模糊，Android 9–11 使用主题实色。顶部悬浮胶囊从同页正文取样，标题和操作按钮绘制在玻璃上方。
- **底部浮动胶囊导航**：
  底栏采用浮动液态玻璃胶囊。玻璃模式的选中胶囊可按压、横向拖动并在松手时回弹。手机端助手入口与导航并列停靠，系统手势区避让由外层处理。
  具体规格：底栏 **54dp** 高（项至少 48dp，内边距 3dp，胶囊圆角），玻璃模式使用 Backdrop 的边缘高光，实色模式使用 0.5dp 描边。浅色另加 6dp `ColorTokens.CardShadowLight` 柔影，图标 22dp + 文字 11sp/13sp。选中胶囊使用 `primaryContainer` 色调，助手入口同为 54dp。
  宽度按「可用空间均分」计算，不得再用 `weight(1f)` 让胶囊随助手开关伸缩：助手位（54dp + 8dp，平板 96dp + 8dp）**恒定预留**，4 个标签均分剩余宽度，整组在可用宽度内**居中**。手机不设项宽上界（360dp 屏 = 4×65 + 内边距 6 = **266dp**，两侧各留 16dp），平板项宽封顶 104dp（胶囊 422dp）。助手关闭时胶囊宽度一个 dp 都不变，只改变整组居中位置，避免开关时跳变。
- **布局间距标准**：
  - 列表项垂直间距统一为 `12.dp`，新增列表一律使用 `12.dp`，不得引入 `10.dp`/`14.dp` 等新变体；
  - 组件内部紧凑排布与图标-文字间隙可用 `4.dp`/`8.dp`；`AppPanel` 只提供表面，不添加内容内边距，普通内容由调用方设置 `16.dp`；设置列表使用 `AppGroupedCard`，行内边距交给 `AppActionRow`；
  - 页面水平边距统一引用 `AppPageHorizontalPadding` (16.dp)，底部边距统一引用 `AppPageBottomSpacing` (16.dp)。
  - 设计检查禁止业务页面使用垂直 `spacedBy(10.dp)` / `spacedBy(14.dp)`；保留紧凑内容所需的 `4.dp` / `8.dp`，不要把所有组件内部间距机械替换为 `12.dp`。

## 3. 触控热区与无障碍 (A11y & Touch Target)

- **48×48 dp 触控热区准则**：
  - 遵循 Android 与 Material 3 官方无障碍规范，所有可点击交互元素（按钮、页头操作图标、开关等）必须满足 **至少 48×48 dp** 的触摸判定范围。
  - 页头图标按钮统一使用 `AppHeaderIconButton`，其视觉大小保持精致的 `36.dp`，底层通过 `.minimumInteractiveComponentSize()` 自动扩展触控判定热区至 48dp。
- **语义与文本无障碍**：
  - 所有图标按钮必须配置语义清晰的中文 `contentDescription`（如“返回”、“刷新”、“新建 Release”），禁止传空或无意义文本；
  - 关键卡片和列表项设置 `role = Role.Button` 或 `Role.Tab`；筛选项必须暴露选中语义，单选筛选组使用 `selectableGroup`；
  - 文本排版禁止使用定死容器高度（如严禁 `.height(40.dp)` 包裹未知长度文字），应使用 `.heightIn(min = 40.dp)` 或内边距自撑开，防止系统大字号模式下文本被截断。

## 4. 动效与触觉反馈系统 (Motion & Haptics)

- **动效令牌 (`ui/theme/Motion.kt`)**：
  - 禁止在页面内散落手写随意的时间常量；
  - 微交互（图标缩放、指示器、高亮切换）：`MotionTokens.DurationShort` (160ms)；
  - 组件与卡片过渡展开：`MotionTokens.DurationMedium` (240ms)；
  - 页面级转场与弹窗展开：`MotionTokens.DurationLong` (320ms)；加载微光、设备状态旋转和呼吸分别使用 `DurationShimmer`、`DurationStatusRotation`、`DurationStatusPulse`。验证码倒计时等业务时钟保留真实时间，不套用装饰动效时长；
  - 已选定“轻抬入场”：按下使用 `MotionTokens.pressTween()`（75ms），松开使用 `releaseTween()`（140ms）；`pressFeedback` 默认采用 `MotionTokens.PressedScale`（0.995）并下移 1dp，启用减少动效时跳过。胶囊按钮使用 §6 的专用缩放值。主标签使用 `tabTween()`（180ms）交叠淡化，导航指示器使用 `navigationTween()`（200ms）；二级页面进入使用 `standardTween()`（240ms）轻抬 14dp，退出使用 `exitTween()`（150ms）轻移 6dp，返回时方向相反，不缩放整页。开关位移使用 `exitTween()`，展开与弹层仍使用无过冲的 `softSpring()` / `sheetSpring()`。
- **触觉微反馈 (`AppHaptics`)**：
  - 底部导航 Tab 切换、`AppSwitch` 开关切换、分段选择：触发 `AppHaptics.tick(haptics)`；
  - `PullToRefresh` 下拉刷新超过临界刻度：触发 `AppHaptics.refreshSnap(haptics)`；
  - 危险操作（如删除、强制同步、权限确认）：触发 `AppHaptics.heavy(haptics)`。
  - 列表滑动操作（`AppSwipeActions`）滑过触发阈值时给一次反馈：普通操作 `tick`，标记为 `danger` 的操作（如归档）`heavy`；未过阈值松手不触发。
- **系统减弱动效与省电降级**：
  - 遵循系统 `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`（通过 `isReduceMotionEnabled()` 统一读取）：开启减弱动效时，底栏指示器、微交互等降级为瞬时切换；
  - `NavigationGlass` 在系统减弱动效或省电模式（`PowerManager.isPowerSaveMode`）下自动跳过 GPU `lens/blur` Shader，降级为轻量半透明实色表面，保障中低端机帧率与续航。

## 5. 组件与视觉令牌（唯一来源）

- **颜色令牌**：只能取自 `ui/theme/Color.kt` 与 `ColorTokens`，严禁在页面内硬编码 `Color(0x...)`。品牌操作使用 `MaterialTheme.colorScheme.primary/onPrimary`；状态使用 `ColorTokens` 的成组前景/底色；扫描器等业务专用色也集中定义在 `Color.kt`。`Theme.kt` 直接组装最终深浅配色，不再二次覆盖。
  - **例外（与 `check:android-design` 的扫描范围一致）**：`ui/startup` 与 `ui/navigation` 不在业务页面扫描范围内。启动页在 Theme 生效前就要出首帧，自带深/浅两套固定渐变底，无法读 `colorScheme`；这类自绘视觉允许保留字面量，但必须像 `StartupAnimation.kt` 的 `StartupPalette` 那样**集中成一个文件内的私有色板**，不得散落在绘制表达式中。
- **字体与形状**：排版样式使用 `MaterialTheme.typography`（由 `AppTypography` 注入），业务页面不覆盖数值字号。正文用 `body*`、辅助标签用 `label*`、大数值或验证码用 `display*`；圆角规范使用 `AppShapes`（独立卡片统一为 20.dp 圆角）。
- **长内容与特殊排版**：通用组件不覆盖数值字号；七列课表的紧凑规格取自 `Type.kt` 中的 `AppTimetableTypography`，头像和收拢页头保留按尺寸计算的字号。指标值与单位允许换行，详情行按实际文字宽度切换上下排布，默认完整显示；仅次要信息或业务明确指定行数时允许省略。
- **可点击详情行**：复制行显式保留 48dp 最小高度，提供“复制”提示、点击/长按操作语义和短暂“已复制”反馈；非交互详情不增加按钮热区。
- **通用组件复用**：
  - 二级页面骨架：`AppSubPage`
  - 卡片面板：`AppPanel`
  - 页头操作：`AppSecondaryHeader` / `AppHeaderIconButton`
## 6. 统一按钮体系与操作规范 (Button System Specification)

全 App 所有页面的按钮必须统一使用封装好的主题色柔光平面胶囊按钮族（位于 `ui/components/button/AppButtons.kt`），**严禁在任何业务界面裸写 Material 3 原生 `Button`、`FilledTonalButton`、`OutlinedButton`**。

- **三级按钮体系选型准则**：
  1. **主行动按钮 (`AppButton`)**：
     - **视觉形态**：全圆角胶囊 `RoundedCornerShape(50)`，最小高度 `48.dp`；
     - **实色表面**：以 `colorScheme.primary` 为基色；浅色为蓝底白字，深色为浅蓝底深字，文字取 `onPrimary`；
     - **表面层次**：`AppButtons.kt` 的 `appButtonFinish` 统一绘制纵向微渐变、1dp 顶部受光细线和 1dp 中性投影。按下时顶部受光减弱，投影随按钮整体缩放，保持原有高度。业务页面不要另加底部暗边或彩色投影。
     - **纯净原则（坚决不泛白）**：仍然**禁止**在按钮表面叠加覆盖大面积的半透明白色高光雾层；受光只允许是 `appButtonFinish` 画的那条 1dp 顶部细线，蓝白文字对比必须锋利纯正；
     - **交互触觉**：三级胶囊按钮共用 `AppPillButton`，按下时按 `AppButtonPressedScale` 缩至 0.985 并下移 1dp，松开平滑恢复。主、次按钮使用 `AppHaptics.tick`，危险按钮使用 `AppHaptics.heavy`。
     - **状态集成**：直接支持 `loading = true` 与 `icon`；加载时保留操作文字、显示小进度图标并禁用重复提交，预留图标宽度保持尺寸一致，同时提供“处理中”的读屏状态。无需外层手写 `CircularProgressIndicator` 样板代码。
  2. **次要行动按钮 (`AppSecondaryButton`)**：
     - 采用全圆角胶囊、中性 `surfaceContainerHigh` 微渐变底色（顶部略亮），配 1dp 顶部受光、1dp 内侧发丝描边和 1dp 中性影，不加彩色渐变边框，用于“取消”、“查看说明”、“返回查询”、“写入 NFC”等次要操作，清爽通透，绝不发灰泛白。
  3. **危险/破坏性按钮 (`AppDangerButton`)**：
     - 采用主题 `error` / `onError` 配对，表面处理与主按钮一致（红色微渐变 + 1dp 受光 + 1dp 中性影），用于“删除”、“撤销”、“清空”、“重置”等不可逆高危操作，警示明确、质感高级。
  4. **弹窗按钮配套**：
     - 弹窗内的操作按钮统一使用 `AppDialogPrimaryButton`、`AppDialogSecondaryButton`、`AppDialogDangerButton`，底层已全量委托映射至上述三级胶囊按钮。
     - 注意这三个符号位于同包的 **`ui/components/button/AppDialogButtons.kt`**（不是 `AppButtons.kt`）；`AppButtons.kt` 只放三级胶囊主体与行内危险微胶囊。
  5. **行内轻量危险微胶囊 (`AppInlineDangerButton`)**：
     - 专用于列表项、卡片行内右侧的次要危险操作（如“撤销会话”、“移除设备”、“解绑”），高度自适应约 `26~28.dp`，采用柔和微透危险红 + 浅红发丝微切边 + 全圆角胶囊，警示明确且体量克制，严禁在列表项行内塞入全尺寸大红实心按钮以防遮挡同行信息。
     - 真实取色以 `ColorTokens.Red` 为准：`container = #FEF2F2`、`foreground = #B91C1C`、`border = #FECACA`（`AppButtons.kt`）。严禁硬编码形如 `#FEE2E2` 的近似色。
  6. **行内文字操作 (`AppTextAction`)**（2026-12-12 新增）：
     - **只用于自带底色的容器里的操作**：区块标题栏（`AppSectionHeader.trailing`）、工具条、提示条（`AppToast` 的重试）。无底色、无描边、无投影，只有 `labelMedium` 文字和一条可选的 14dp `›`，与标题同层。
     - **红线：这些位置禁止用 `AppSecondaryButton`**。标题栏自身是 `surfaceContainerHigh` 的浅色条，次要按钮的白微渐变 + 1dp 受光 + 发丝描边叠在灰条上会变成"带亮边的白块"，比标题还抢眼（用户 2026-12-12 明确否掉）。需要"明显是个按钮"时改用 `AppFilterChip`，或把操作挪到卡片正文里，不要退回胶囊。
     - `color` 默认 `onSurfaceVariant`；放在深色/彩色容器里（toast）传该容器自己的强调色。
  7. **按钮尺寸分级（2026-12-06 定稿，三档，触控热区始终 ≥ 48dp）**：
     - **48dp（默认，不传参）**：页面或表单级别的主操作——登录、保存、提交、查询、页面底部的唯一主按钮，以及与主按钮成对出现在表单底部的一组按钮。
     - **40dp（`height = 40.dp`）**：卡片内的操作行、面板里成排或成列堆叠的次要操作、弹窗正文里的辅助操作、页脚的次级入口。
     - **36dp 紧凑版（`height = 36.dp, compact = true`）**：与文字同行的行内操作、建议/快捷指令、工具条（日期切换、筛选开关）、卡片里的“展开/查看明细”、列表末尾的“加载更多”。
     - 选档看的是**按钮所在的层级**，不是按钮的种类：同一个次要按钮，在表单底部是 48dp，在卡片里是 40dp，贴着文字时是 36dp。不要给整页的按钮一律用默认高度，也不要为了“显眼”把卡片内操作放大到 48dp。

- **按钮设计红线**：
  - **严禁**使用直角、小圆角（如 8dp/10dp/12dp）或方形按钮，必须保持 `RoundedCornerShape(50)` 胶囊圆角；
  - **严禁**在按钮表面覆盖白色渐变雾层导致表面泛白起雾（`appButtonFinish` 绘制的 1dp 顶部受光细线不在此列）；
  - **严禁**在业务页面私自使用原生 `Button(...)`、`OutlinedButton(...)` 拼凑粗糙按钮。

- **表单与选择**：输入框统一使用 `AppTextField`，采用外置标签与图标、主题实色表面和轻阴影；单行使用全圆角胶囊，多行使用 24dp 圆角，默认无描边，聚焦与错误时显示对应描边。日期、时间等弹出选择器的入口使用 `AppPickerField`，采用 16dp 圆角、主题字段底色（`surfaceContainerLow`）且无描边，右侧箭头装在圆形底衬里，传入 `expanded = true` 时箭头旋转 180° 并切到主色浅底，不要用禁用输入框包裹点击事件；`AppSelectField` 展开后是共享底部滚轮弹层（复用 `AppWheelPicker`），居中项主色加粗、其 `detail` 显示在滚轮下方，点「完成」才写入选中值，点空白处或返回键关闭即放弃；选项行保留单选语义。弹窗不叠加白色高光，按钮区间距为 12dp。

## 7. 加载与网络容错规范 (Loading & Resilience)

- **骨架屏优先原则**：
  - 页面初次加载或长列表异步拉取时，严禁使用突兀的居中大菊花。应采用 `GlassShimmerList` 预占位，数据到达后自然渲染；
  - 微光动画必须使用 `Modifier.glassShimmer(dark)`，渐变光斑自适应深浅色，禁止生硬刺眼的白光。
- **列表状态与就地重试**：
  - 列表优先用 `LazyListScope.appListState`。首次加载显示骨架，首次查询失败显示 `AppErrorState`，只有成功且无记录时才显示空态。刷新失败保留已有内容，用 `AppFeedbackBanner` 提示并提供重试。
  - 并发查询各自维护加载和错误状态。重试只重新读取失败的分区，沿用当前筛选条件和失败页码。切换账号、仓库或查询条件后清除不匹配的旧结果与错误。
  - 根据接口状态和错误码区分平台会话失效、学校账号需登录及普通查询失败，禁止匹配错误文案。预约、取消、删除和发起构建等操作失败后由用户确认是否再次提交，不绑定查询重试。

- **反馈类型与持续时间**：
  - `Success` 表示已完成的操作，默认 4 秒后关闭，并采用系统无障碍建议的停留时间；
  - `Info` / `Warning` / `Error` 默认持续显示。离线、待同步、功能边界等持续状态使用 `Info` 或 `Warning`，并设置 `showCloseButton = false`，由真实状态解除提示；
  - `error = false` 仅用于成功结果，不用于一般说明；重试优先重读数据，不自动重放删除、预约等有副作用的操作。
- **应用级短提示（顶栏灵动融合 + 顶栏下挂 `AppToast`）**：
  - 成功提示在挂载标准顶部悬浮胶囊（`AppSecondaryHeader`）的页面直接融入顶栏胶囊平滑变形展示（约 4 秒自动恢复，支持轻点或横向滑走提前关闭，不与导航胶囊叠层）；全局搜索等无标准标题胶囊的页面自动回落到顶栏正下方悬浮展示。
  - 错误提示与离线状态胶囊统一锚定在顶部导航胶囊正下方（`AppTopBarFloatingOverlayTopOffset`），不遮挡返回键与操作按钮；错误提示持续显示，带关闭按钮，可横向滑走，只有读数据失败（`SECTION_REFRESH_ERROR_PREFIX` 开头）才显示「重试」，重试即刷新当前页。
  - 业务页面要弹一次性短提示时用 `LocalAppFeedback.current.show(message, error)`，由外壳统一展示；**禁止在 `ui/feature`、`ui/components` 里直接调用系统 `Toast.makeText`**（`check:android-design` 的 `toast` 规则会拦截）。Activity 层（NFC 写入、内置浏览器）不在 Compose 外壳内，仍可使用系统 Toast。
- **可撤销的移除操作**：通知归档与待办删除都先在界面隐藏，底部出现带「撤销」的成功横幅，5 秒后或离开页面时才真正提交。待办删除因此不再弹确认框；新增同类"误触可恢复"的移除操作沿用这一模式，不可恢复的操作仍走 `AppConfirmDialog`。
- **系统通知分组**：`AlertNotifier` 按渠道分组，同一渠道有两条及以上时补发只含条数的摘要通知（不带正文、不重复响铃）；应用自行取消子通知后要调用 `cancelEmptyNotificationGroupSummaries` 收走空摘要。
- **长列表**：记录和候补任务按项接入页面 `LazyListScope`，多列阅览区和座位用 `appGridItems` 按行加载，并提供稳定的业务标识。需要保留空间位置的固定座位图沿用专用布局。

## 8. 隐私安全与系统集成 (Security & System)

- **多任务后台防窥屏与悬浮窗兼容**：
  - API 33+ 优先调用 `Activity.setRecentsScreenshotEnabled(false)` 实现系统级多任务缩略图遮蔽；API 32 及以下在非分屏状态下由 `onPause` 追加 `FLAG_SECURE`、`onResume` 解除，避免破坏分屏预览与前台正常截屏；
  - 触摸劫持防护（`dispatchTouchEvent`）仅拦截完全遮挡（`FLAG_WINDOW_IS_OBSCURED`）并给出防抖提示，放行国产系统悬浮球/小窗产生的部分遮挡（`FLAG_WINDOW_IS_PARTIALLY_OBSCURED`）。
- **内置浏览器凭据安全与协议拦截**：
  - 外链自动登录密码与初始 Cookie 必须经一次性内存暂存盒 `WebLaunchSecretStore`（5 分钟 TTL、取出即销毁）通过令牌交接，严禁明文写入 `Intent` Bundle；
  - `PlatformWebActivity` 的 `shouldOverrideUrlLoading` 必须拦截 `file/content/intent/javascript/data/blob/about` 等危险 Scheme，外部跳链一律附加 `CATEGORY_BROWSABLE`；系统返回使用 `BackHandler(enabled = canGoBack)` 保障 Android 14+ 预测性返回手势。
- **路由与返回转场**：
  - 主标签切换仅交叠淡化；二级路由采用 `slideInVertically` / `slideOutVertically` 短距离轻抬与淡入淡出，返回使用相反方向，时长统一取自 `MotionTokens`。保留导航栈与系统返回行为，不缩放整页。

## 9. 架构与设计红线

- **严禁私造页面骨架**：二级页面必须统一接入 `AppSubPage`，不得自行拼凑带有未避让安全区的容器。
- **严禁直角与彩色边框**：不新增直角面板、彩色粗边框或高饱和度投影。
- **严禁私造与裸写按钮**：严禁在任何业务页面直接使用 Material 3 原生 `Button`、`FilledTonalButton`、`OutlinedButton`；严禁使用直角或方形按键，所有按钮必须统一引用 `AppButton`、`AppSecondaryButton` 或 `AppDangerButton`。
- **严禁按钮表面泛白**：严禁在按钮上方覆盖半透明白色反光雾层，确保科技蓝纯净通透。
- **行内文字与图标操作的口径**（2026-12-06 收口）：业务页面**不再使用** Material 3 原生 `TextButton` / `IconButton`。行内文字操作用 `AppSecondaryButton(compact = true, height = 36.dp)`（需要主次时主操作用 `AppButton` 同参数，破坏性操作用 `AppDangerButton` 同参数或 `AppInlineDangerButton`）；行内图标操作（编辑、删除、添加等）用 `AppHeaderIconButton`，删除类传 `iconTint = MaterialTheme.colorScheme.error`。仅两处例外保留原生 `IconButton`：输入框内部的清除/可见图标（应封装在 `AppTextField` 内），以及压在深色取景背景上的扫码登录返回键。
- **筛选标签**：统一用 `ui/components/filter/AppFilterChip`，不要在页面里裸写 Material 3 原生 `FilterChip`。
- **严禁页面内部重复调用 `statusBarsPadding()`**。
- **严禁混用状态跳转与路由栈**：二级路由必须登记在 `parentTabForSubScreen`。
- **状态归属**：`AppUiState` 管理会话、导航、应用级反馈和跨页面分区刷新状态。业务数据放在 `ui/feature/<域>/` 下的 `FeatureStateHolder` 中。页面投影显式接收所需状态，`AppViewModel` 用 `deriveState` 或 `combine` 组合订阅，不向全局状态回填副本。
  - 独立请求参照 `GitHubProjectsStateHolder`，检查 `canRequest`，通过 `handleRequestFailure` 处理会话失效，用 `clearPendingState` 复位忙碌标记。共享分区由 `SectionRefreshController` 调度缓存、刷新、去重与取消。网络和磁盘操作放在 `MutableStateFlow.update` 之外。
  - `OperationsDataStateHolder` 管理运维数据，`IotDataStateHolder` 管理设备和场景，`WorkspaceDataStateHolder` 管理外部应用和每日新闻。`PersonalWorkspaceStateHolder` 供首页、搜索、助手和提醒调度共享待办、待同步数量、通知、提醒偏好与助手摘要。
  - 锁屏时取消未完成的请求，切换账号或退出时重置账号范围内的内存状态。保留按账号存储的离线待办队列，异步结果写回前核对所属账号。
- **用户可见文案保持规范中文**（保留产品名、标准代码或国际协议字段原样）。
- **依赖组装统一走 `AppContainer`**（`AppContainer.kt`，2026-11 引入）：SessionStore、PlatformApi、各 Preferences/Store 等跨域共享组件只在容器创建一次，AppViewModel、MainActivity、`AuthenticatorViewModel` 从 `MyControlApplication.container` 获取，界面与 ViewModel 层不要再次 `new`。**后台组件分工**：无实例账号作用域的 `SessionStore`、`ExpenseLedgerStore`、`PlatformApi` 可直接复用容器单例；带有按实例保存“当前账号”的 `PersonalWorkspaceStore`、`AlertNotifier` 仍按需独立实例化（内部已通过进程级静态锁保障并发安全），避免后台任务覆盖前台账号作用域。带跨域回调 wiring 的 StateHolder/Controller 仍绑定 AppViewModel 私有状态，不属于容器职责；2026-12-31 起按业务域拆到 `ui/wiring/`（`CampusWiring` 校园与学生服务、`WorkbenchWiring` 工作台与外部数据、`PersonalWiring` 个人工作台）装配，AppViewModel 只保留 wiring 构造、同名转发访问器与跨域编排，页面调用点不变。沿用手工容器，不引入 Hilt/Koin。
- **图片加载与本地大存储红线**：
  - `MyControlApplication` 已实现 Coil 3 `SingletonImageLoader.Factory`（复用 `HttpClientProvider.client`、20% 内存缓存、64MB 磁盘缓存与 SVG 解码器）；列表图片统一使用 `AsyncImage` + 静态底图占位，禁止在列表项内使用 `SubcomposeAsyncImage`。
  - **大体积二进制与缓存禁止写入 `SharedPreferences`**：响应快照（`ResponseSnapshotStore`）与待办原图（`TodoSourceStore`）统一采用应用私有目录按路径/ID 分片的原子加密文件（`.tmp` → `renameTo`）+ Keystore 缓存密钥句柄，严禁再向 `SharedPreferences` 写入大体积 JSON 或 Base64 图片。
- **弱网韧性与后台合规**：
  - `PlatformHttpClient` 仅对幂等 `GET`/`HEAD` 在瞬时网络错误或 `429`/`502`/`503`/`504` 时执行受控指数退避重试（每次重试重新签发 DPoP 防重放），并对同账号同路径并发 `GET` 执行在途请求合并；严禁对 `POST`/`PUT`/`DELETE` 自动重试。
  - 桌面小组件 `onUpdate` 必须使用 `goAsync()` + IO 协程，快捷磁贴与通知监听服务严禁在主/回调线程执行磁盘或 Keystore IO；WorkManager 后台同步需限制重试次数与显式退避策略，大文件下载前需做磁盘可用空间预检。
- **API 分层**：`PlatformApi` 负责组装 HTTP 通道和各域 Repository，统一提供缓存、离线状态与请求元数据。业务接口直接通过 `api.operations`、`api.campus`、`api.iot`、`api.workspace` 等对应仓库调用，禁止在网关添加同名转发。解析函数就近放在对应 Repository 文件内，跨文件复用时才提升为 `internal`。
- **平台会话与内置浏览器登录态必须解耦**：`SessionStore.clear()` 默认只清平台会话；只有「用户主动退出登录」和「换账号」才允许清 WebView 的 Cookie 与网页本地存储（`WebSessionStore.clear()`）。会话过期、401、refresh 失败、密钥损坏都属于同一账号内的会话重建，**严禁**顺手清浏览器数据，否则用户每次重登 App 都要把所有网站重输一遍。WebView 所在 Activity 的 `onPause()` 必须调用 `CookieManager.flush()`，否则进程被系统回收时未落盘的会话 Cookie 会丢。

## 10. 标准公共组件库体系 (Component Library)

工程已建立公共组件库，所有通用 UI 必须优先复用位于 `cn.pxyb.mycontrol.ui.components` 及 `cn.pxyb.mycontrol.util` 中的标准化组件，严禁在业务界面私自复制粘贴或手写重复实现：

业务页面、状态和业务专用组件归入 `ui.feature.<业务>`；导航与认证外壳归入 `ui.navigation`，启动界面归入 `ui.startup`。公共组件不依赖业务包。业务请求沿用现有 StateHolder / Controller，必须接入账号切换时的状态重置和锁屏、退出时的请求取消。

| 模块子包 | 组件名称 | 核心功能与设计亮点 |
| :--- | :--- | :--- |
| **`ui.components.input`** | `AppTextField` | 圆润胶囊输入框，外置标签与图标，保留清空、密码显隐与就地错误提示；多行使用大圆角 |
| | `AppSearchBar` | 现代全圆角胶囊搜索栏，支持实时清空按键与回车键盘响应 |
| | `AppPickerField` | 日期、时间等选择器入口，与选项字段共享表面和按钮语义，展开时箭头旋转 |
| | `AppSelectField` / `AppSelectOption` | 统一下拉选择字段，展开为底部滚轮弹层，支持说明、前置图标、禁用态与占位文字 |
| **`ui.components.picker`** | `AppWheelPicker<T>` | 解耦的高性能惯性轮盘，集成触觉微震动反馈与正居中选中指示区；`itemContent` 可自定义行内容 |
| | `AppDatePickerModal` | 年月日标准滚轮弹窗，支持“今天/明天/周几”智能相对标签 |
| | `AppTimePickerModal` | 时分滚轮弹窗，支持开放范围、步长限制与弹窗自适应联动 |
| | `AppTimeRangePicker` | 起止双联时段卡片选择器，支持最短/最长时长合规校验与常用时长快速顺延推算 |
| **`ui.components.display`** | `AppActionRow` | 标准单元格行，支持图标底衬、双行文案、自定义尾部与按压弹性缩放 |
| | `AppSwitchRow` | 标准设置开关行，严格满足 48×48 dp 无障碍判定，自带振动反馈 |
| | `AppDetailRow` | 键值详情行，支持单行/折行对齐与一键点击/长按复制到剪贴板 |
| | `AppMetricCard` | 现代指标展示小卡片与自适应网格看板 (`AppMetricDashboard`) |
| | `AppAvatar` | 支持网络加载、首字母自动散列主题状态色兜底与在线状态圆点 |
| | `AppQrCode` | 二维码白底、留白与加载失败占位；登录和绑定流程由业务处理 |
| | `AppDivider` | 统一规范的发丝分割线，支持自定义起止内边距 |
| **`ui.components.feedback`** | `AppFeedbackBanner` | 主题反馈横幅；成功默认 4 秒关闭，信息/警告/错误默认持续显示，支持读屏播报、系统建议停留时间与就地重试 |
| | `appListState` | 列表首次加载、空态、查询失败和保留已有内容的刷新失败反馈，见 §7 |
| | `AppEmptyState` | 标准居中空状态，带主题圆形底衬图标、主副说明文案与主次操作胶囊按键 |
| | `AppErrorState` | 标准错误面板，集成就地一键重试机制 |
| **`ui.components.filter`** | `AppFilterChip` / `AppFilterBar` | 带选中语义的胶囊多维筛选栏，支持横向平滑滚动 |
| | `AppSegmentedControl` / `AppChoiceRow` | 分段单选与带标题的选项行，统一选中语义和交互 |
| **`ui.components.dialog`** | `AppDialog` / `AppDialogSize` | 主题实色弹窗容器与尺寸档位，统一遮罩、圆角与进出场 |
| | `AppConfirmDialog` | 标准二次确认弹窗，危险操作必须走此组件而非自绘 |
| | `AppDialogForm` | 弹窗内表单容器，统一字段间距与校验提示位 |
| **`ui.components.interaction`** | `pressFeedback` | 统一按压弹性微缩放修饰符，自带触觉反馈；禁止各页面自行实现缩放动画 |
| | `AppSwipeActions` / `AppSwipeAction` | 列表项横向滑动操作：右滑露出 `startAction`、左滑露出 `endAction`，过阈值松手触发并回弹。滑动只是快捷方式，必须同时保留等价的按钮入口；禁止各页面再手写 `detectHorizontalDragGestures` |
| **`ui.components.clipboard`** | `rememberAppClipboard` / `copyEphemeralText` | 全应用唯一的剪贴板入口。页面用 `rememberAppClipboard()` 拿 `copy(text, label, sensitive)` 与 `readText()`；验证码、恢复密钥这类一次性凭据用 `copyEphemeralText` 到期自动清理。禁止再直接用 `ClipboardManager` 或已弃用的 `LocalClipboardManager` |
| **`util`** | `QrUtils` | 集中统一的 Data URL Base64 二维码安全解析工具，杜绝各 Screen 私有重复实现 |
| | `DateTimeUtils` | 集中统一的平台时间、分钟值和相对时间格式化；仅需日末端点的业务显式传入 `allowEndOfDay = true` 解析 `24:00` |
| | `BoundedInput` / `DeviceAuthentication` | 输入长度与格式边界校验、设备生物特征/凭据认证包装 |

> 本表记录**公共约定面**，不是全量清单。其余已抽取但仍未登记的公共组件包括：`AppSwitch`、`AppNotificationButton`、`AppLoadingState` / `AppShimmer` / `AppSkeleton*` / `AppToast`、`AppIconTile` / `AppListCard` / `AppMetricCell` / `AppSectionHeader` / `AppStatusBadge` / `AppStatusStyle` / `QuickActionGlassTile`、`AppGroupedCard`、`UiLayout.kt` 自适应网格助手，以及顶层 `ui.legal`、`ui.scanner`、`ui.state`（`ActionStateHolder` / `FeatureStateHolder`）。新增代码复用这些组件前，先确认签名再引用；不要把未登记的组件当成不存在而另写一份。

## 11. 设计检查与组件预览

- 根目录运行 `npm.cmd run check:android-design`，检查业务页面的原生按钮/字段/弹窗、硬编码颜色/字号、非标准垂直间距和系统 Toast；已接入根 `check` 和 Android CI。
- 公共组件目录同时检查硬编码颜色与数值字号（包括条件字号）；作为封装实现使用原生控件和紧凑内部间距不触发业务层禁用规则。
- 专用验证码输入保留 `BasicTextField`，身份码全屏展示保留专用 `Dialog`；这些例外不允许扩展成普通表单的替代体系。
- `app/src/debug/java/cn/pxyb/mycontrol/ui/components/DesignSystemPreviews.kt` 提供浅色、深色、深色大字号和窄屏 1.5 倍字号预览，仅进入 Debug 源集。预览涵盖按钮加载/禁用、字段错误、筛选选中、持续反馈、长名称、长指标值与单位、可复制长详情。
- 同目录的 `AdaptiveLayoutPreviews.kt` 提供平板竖屏（700dp）、平板横屏（1280dp，含深色与 1.5 倍字号）和矮窗口预览，用于检查导航轨切换点、`AppSectionColumns` 与 `AppAdaptivePanes` 的回落；断点与各路由宽度由 JVM 单测 `AdaptiveLayoutTest` 锁定。改动大屏骨架后两处都要看。
- 源码检查和 Kotlin 编译不能代替实际渲染、TalkBack 或真机性能验证；报告时分别说明。
- 「状态 → 维护 → 环境变量对照表」（`ui/feature/envreference/`）是根目录 `.env.example` 的中文说明，纯本地静态内容，不请求服务器、不显示真实取值。`.env.example` 增删或改名变量时必须同步 `EnvReferenceCatalog.kt`，根目录 `npm.cmd run check:env-reference` 会校验两侧变量名一致（已接入根 `check` 和 Android CI）；条目只能用 `required(` / `keep(` / `optional(` 构造，密钥类条目不得填写 `example`。

## 12. 设备侧回归测试 (androidTest)

`app/src/androidTest/java/**` 包含以下五组设备侧回归用例。

| 用例集 | 锁定的界面契约 |
| :--- | :--- |
| `LoginScreenTest` | 账号密码决定登录按钮可用性、二次验证满 6 位才可提交、人机验证未完成时保持禁用、错误横幅与建议账号预填 |
| `StartupAppUpdateDialogTest` | 每个更新阶段与按钮文案/可用性一一对应，下载中不可重复触发安装，失败态保留重试入口 |
| `LibrarySeatReservationScreenTest` | 进入即触发概览/我的预约/当前使用三条加载，三个页签可切换且切走后隐藏查询条件 |
| `GitHubProjectsScreenTest` | 仓库列表/账号卡片/空态随状态渲染；点开仓库按 `owner/repo` 触发 Releases 加载并展示结果 |
| `SchoolAccountLoginDialogTest` | 学校账号短信登录弹窗：手机号满 11 位才触发发码、验证码满 6 位才触发登录、未发码时不可提交、隐藏态不渲染字段 |

运行：`./gradlew :app:connectedDebugAndroidTest`（需模拟器或真机）。Android CI 对涉及 Android 的 PR 使用 API 35 模拟器运行这项检查，结果计入 `Android CI 汇总`。根目录 `npm run check` 不运行设备测试。

写用例的三条约定：

- 只断言**界面契约**（可输入、可用性、回调收到的参数），不连后端、不依赖真实账号；鉴权与业务规则由 JVM 单测负责。
- 交互节点优先用 `Modifier.testTag` 定位（已有 `login-username` / `login-password` / `login-factor` / `update-primary`），不要靠中文文案变化就能失效的匹配。
- 需要提交表单时优先 `performImeAction()` 而不是点按钮：软键盘可能遮挡底部按钮，导致点击被吞掉、用例随机失败。

## 13. 本机验证口径（默认只跑必要项）

产物一律由 GitHub Actions 出，本机**不出包、不打 Release**：

- `android-release.yml` 在 push 到 main 时跑 `assembleRelease`，签名 keystore 是仓库 secrets，本机没有 keystore，打出来的是未签名包，与线上产物无关。
- `android-ci.yml` 在 PR 时跑 `./gradlew :app:testDebugUnitTest :app:compileDebugKotlin :app:lintDebug :app:assembleDebug`。

所以本机编译的唯一目的是**别推一个明显编不过的提交上去**，不是产出任何东西。

**安卓改动的默认验证（约 20 秒）**

```bash
npm.cmd run check:android-design                       # 约 0.2 秒，静态规范扫描
cd apps/android-app && ./gradlew :app:compileDebugKotlin   # 约 20 秒，抓语法/类型/签名错误
```

**以下都属于"用户明确要求才做"，不要默认在本机跑**：`assembleDebug`（装真机时才需要）、`assembleRelease`（本机无 keystore）、`connectedDebugAndroidTest`（需设备）、`lintDebug` / `lintRelease`（交给 CI）。

**按改动类型追加的最小项**

| 改动 | 追加命令 |
| :--- | :--- |
| 新增或改动 JVM 单测（`app/src/test/**`） | `:app:testDebugUnitTest` |
| 新增或改动设备侧用例（`app/src/androidTest/**`） | `:app:compileDebugAndroidTestKotlin` |
| 改 AndroidManifest / 资源 / 权限 / 新增四大组件 / 新增依赖 | `:app:lintDebug`（lint 失败会让 CI 变红，这类改动必须补跑） |
| 要装到手机上验证 | `:app:assembleDebug` |

**环境与耗时基线**

- JDK：用户级 `JAVA_HOME` 指向的旧路径 `D:\My-ruanjian\Android Studio\jbr` 已于 2026-12-12 失效（Android Studio 改到 `C:\Program Files\Android\Android Studio`，其 `jbr` 是 JDK 25，Gradle 8.14.5 不认，报错只显示一行 `25.0.4`）。本机可用的 JDK 17 在 `C:\Users\25912\.jdks\ms-17.0.18`，编译显式指定：`JAVA_HOME="C:/Users/25912/.jdks/ms-17.0.18" ./gradlew :app:compileDebugKotlin`（冷启动约 2 分 20 秒）。
- Gradle 已开启 configuration-cache。`compileDebugKotlin` 无改动约 10 秒（全命中缓存），改一个叶子文件约 20 秒，改 `AppViewModel` / `AuthenticatedShell` 这类被大量依赖的中枢文件约 35 秒——这是影响扇出的正常代价，不是配置问题。
- 命令行的编译只是兜底：在 Android Studio 里改动时 IDE 会实时标红，无需再跑编译。

