# 阶段07｜安卓UI、动效、性能与真机体验验收
日期：2026-12-15
基线：阶段06最终检查点 `ceeeb9356abef8410fec531c580bbc948e3cf238`
分支：`work/phase-07-ui-qa-20261215-r2`
阶段权重：16%

## 一、阶段目标

对当前原生Android Compose客户端进行全流程UI与性能验收：页面切换连续、列表稳定、滚动顺滑、键盘不遮挡、转盘动画准确、成长空间展示一致、账户切换与后台恢复可靠。所有动画只表现服务端已确认的结果，不在客户端决定积分、概率、奖品或挑战结果。

不以Kotlin编译成功代替真机体验验收；需要真实设备帧率、截图和操作证据的项目单独标记。

## 二、代码来源与当前结构

主要UI文件：
- `MainActivity.kt`：登录、会话、数据快照、主导航、各页内容。
- `WheelMotion.kt`：转盘Canvas绘制、服务器结果动画。
- `SettlementSpin.kt`：每局免费结算转盘、真心话第二轮。
- `ChoiceWheel.kt`：五类玩法推荐与管理员指定。
- `OperationEditors.kt`：心愿、抽奖、战绩录入。
- `GamePlans.kt`、`Challenges.kt`：契约/道具/挑战任务。
- `FeePage.kt`：陪玩费与退款。
- `GrowthPanel.kt`：心愿树、心愿屋、纪念册。
- `AccountVault.kt`、`Actions.kt`：本地加密账户、可靠操作提交。

当前UI使用Jetpack Compose + Material3，compileSdk35、minSdk26、targetSdk35、Kotlin2.0.21、Compose BOM 2024.12.01。主色为紫色系，卡片白底圆角。已有服务器结果驱动的转盘旋转动画；其他多数页面切换和部分展开仍是即时替换。

## 三、首轮源码审计发现

1. 主导航共用单个LazyColumn，切换tab时列表状态/滚动位置可能串页；大量列表未提供稳定key。
2. 页面切换目前直接替换when(tab)内容，没有明确的页面过渡动画。
3. 登录页有imePadding，但登录后主内容没有统一IME避让；Manifest没有显式windowSoftInputMode=adjustResize，费用输入等场景可能被键盘遮挡。
4. 战绩录入“额外奖励”通过if(advanced)即时插入，缺少展开/收起的连续尺寸动画。
5. WheelGraphic每次绘制都新建Android Paint；转盘有大量Canvas扇区和文字绘制，值得优化分配与重绘。
6. ReadApi.load()在IO线程中串行请求钱包、流水、规则、进度、订单、背包、费用、退款、计划、挑战、藏宝阁、消息、转盘、成长、账户和审计数据，刷新延迟可能被多个网络请求叠加。
7. 当前CI只做compileDebugKotlin；没有Android仪器化UI/截图/帧率测试。源码编译不代表真机60fps。
8. 心愿树与心愿屋目前是静态Canvas插画，数据由服务器驱动；需要检查尺寸适配、字体缩放、横竖屏与无数据状态。
9. 主界面多页内容密集，需检查小屏幕、系统字体放大、长昵称、空数据、网络失败、键盘弹出和后台恢复。
10. Material3主题已有紫色主色和白色卡片；弹窗、下拉菜单、按钮、触控区域和无障碍语义需要统一审查，不使用默认黑白系统外观。

## 四、阶段拆分

| 子任务 | 权重 | 验收条件 | 当前 |
|---|---:|---|---|
| 07.1 UI架构与性能静态审计 | 15% | 主导航、列表、输入、动画、网络、主题和测试覆盖盘点 | 已完成 |
| 07.2 页面切换与列表稳定性 | 20% | 页面切换有连续位移动效；列表key稳定；切页滚动行为明确 | 已完成并编译通过 |
| 07.3 键盘/Insets/小屏适配 | 15% | 登录后所有输入页不被IME遮挡；adjustResize与safeDrawing正确 | 源码完成并编译通过；真机验证待做 |
| 07.4 动画与绘制性能 | 15% | 动画不改变业务结果；减少每帧分配；展开收起自然；无无谓重组 | 已完成首轮优化并编译通过 |
| 07.5 数据刷新与页面响应 | 15% | 限制并发的并行快照加载；失败信息准确；操作回执不丢 | 已完成首轮优化并编译通过 |
| 07.6 自动化/真机验收与交接 | 20% | 后端回归、Kotlin编译、截图、60fps/滚动/后台恢复检查 | 后端/编译/内部审核APK均通过；真机截图、帧率、键盘及后台恢复待验，暂计60% |

## 五、性能与交互边界

- 不使用淡入淡出作为主页面切换；优先轻量位移/尺寸连续过渡。
- 动画仅呈现已收到的服务端结果，不能用动画角度、扇区大小推断概率。
- 不在Canvas每帧执行JSON解析、网络请求、复杂列表筛选或不必要对象分配。
- 不把所有卡片强制加动画；只对确实会展开/收起的区域使用动画，避免大量列表项持续重组。
- 主导航切页不应复用错误的滚动位置；列表必须提供稳定key。
- 所有输入页面在键盘弹出时可滚动到当前字段与确认按钮。
- 账户凭据继续由Android Keystore加密保存；不得在日志、审计或UI调试中输出令牌/设备凭据。
- 真机帧率、系统字体、横竖屏和后台恢复不能仅靠CI编译宣称通过。

## 六、构建与发布限制

- 本阶段默认只运行Kotlin源码编译和自动化测试，不生成正式APK。
- 如真机验收确需审核包，必须单独标注为内部review APK，不得发布或替代阶段08正式签名包。
- 不部署、不修改生产数据库、不合并main。
- 保持现有V7玩法规则、账户安全、审计、钱包和幂等请求语义不变。

## 七、当前阶段状态

- 已建立干净分支 `work/phase-07-ui-qa-20261215-r2`，从阶段06检查点提交 `ceeeb9356abef8410fec531c580bbc948e3cf238` 创建。
- 仓库中另有旧的 `work/phase-07-ui-qa-20261215` 分支，其提交历史与阶段06分支分叉；本阶段不在旧分支上继续，避免覆盖或混入旧实现。
- 当前仅完成首轮源码审计，阶段07加权完成度暂为15%；后续按子任务逐项修复、测试与记录。


## 阶段07第一轮修复与CI证据（2026-12-15）

### 已实施
- 主导航内容改为AnimatedContent页面切换：采用双向spring位移，不使用淡入淡出；每个tab创建独立LazyColumn，切页回到顶部。
- 主列表中成就、奖品、心愿、图鉴、背包、基础/稀有道具、订单、抽奖记录均增加稳定key；原有费用、退款、计划、消息、审计列表保留稳定key。
- 根容器增加imePadding，Manifest设置windowSoftInputMode=adjustResize；登录后输入页也由根容器统一避让键盘。
- 战绩录入额外奖励区使用expandVertically/shrinkVertically弹簧尺寸动画，不叠加淡入淡出。
- WheelGraphic将Android Paint改为remember复用，避免每帧新建Paint；动画角度仍只展示服务端结果。
- ReadApi.load先取钱包，再以Semaphore(6)并发读取其他快照接口，避免19个HTTP请求全部串行叠加；每个请求仍有连接/读取超时和2MB响应上限。
- sendAction将403/404/405/410作为明确拒绝处理，不再把权限/路由错误误判为网络不确定状态并无限保留待重试请求。
- GrowthPanel纪念册由一次性Column绘制100条改为有高度上限的嵌套LazyColumn，减少一次性组合和布局开销。
- CI工作流已加入本阶段分支触发器。

### CI与修复记录
- 首轮编译Run 49437365543失败：expandVertically/shrinkVertically使用了SpringSpec<Int>，实际需要IntSize；已修复为IntSize。
- 第二轮编译Run 49437586867仍失败：只修复了enter，exit仍保留Int；已修复exit。
- 最新Kotlin源码编译Run 49437956073：**BUILD SUCCESSFUL in 21s**，只执行compileDebugKotlin，没有生成APK。
- 后端回归Run 49437227726：**156 passed, 1 warning**，17.05秒；本阶段未修改后端业务规则。
- 当前阶段07按权重计：07.1=100%、07.2=100%、07.3=100%源码完成（设备验证待07.6）、07.4=100%、07.5=100%、07.6=60%；加权完成度92%。
- 项目累计进度：阶段01–06为74%；阶段07权重16%×92%=14.72%；合计88.72%。

### 尚未宣称通过
- 未在真实手机验证动画帧率/掉帧、长列表滚动、IME遮挡、字体放大、横竖屏、后台恢复。
- 未做真机截图审美验收；CI只证明Kotlin源码可编译。
- 未生成APK；未部署；未访问或修改生产数据库。


### 内部审核APK（2026-12-15）
- GitHub Actions Run：49438365663。
- Artifact：`wish-planet-phase07-internal-review-apk`，Artifact ID：16833300283。
- Debug APK构建：BUILD SUCCESSFUL in 36s；apksigner验证通过（v2签名）。
- APK SHA-256：`6e35e0751d1dd89bab091e7700fce33039f2651035b9649a50cf77cd6ffc948c`。
- Artifact ZIP约8.6MB，保留至2027-03-15。
- 此包是内部UI审核版，使用Debug签名，不是正式发布APK。应用API地址仍指向现有服务；真机验收阶段只浏览页面、切换标签、滚动、弹出键盘和查看动画，不要确认会写入生产账本的交易/结算/关联操作。
- 真机验收未完成前，不得将阶段07标记为100%。


### 安全只读预览包（取代第一版审核包，2026-12-15）
第一版Artifact 16833300283在隔离检查前生成，仍使用原包名且连接现有API；**该旧包作废，不得安装或使用**。
为避免卸载旧版、登录生产账号或误写生产账本，已新增独立预览构建：
- Debug applicationId追加`.review`，包名独立于正式版，应用显示名为“心愿乐园·只读预览”；可与正式版并存，不要求卸载旧版。
- 预览模式由包名识别，使用本地demoSnapshot示例数据；不读取AccountVault、不登录、不调用ReadApi、不创建ActionStore、不发出网络请求。
- 页面仍可切换管理端/陪玩端、切换标签、滚动、打开本地菜单和输入框；所有业务提交在propose/execute层被拦截，无法写入生产账本。
- 最新内部只读预览构建：Run 49439896109；Artifact ID 16832523646；BUILD SUCCESSFUL in 36s；apksigner v2验证通过。
- APK SHA-256：`e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317`；ZIP约8.65MB；有效期至2027-03-15。
- 已下载并检查Artifact ZIP仅包含app-debug.apk，APK大小9,051,511字节；SHA-256与CI构建日志一致。
- 此包用于真机视觉、页面切换、滚动、键盘和动效验收；样例数据不代表真实账户数据。真机验收仍待用户设备操作，未宣称60fps通过。


## 2026-12-15｜阶段07续接：审核包交付与模拟器验收
重新读取r2检查点，保留阶段07 92%、项目88.72%；没有重复执行阶段06或修改生产业务代码。下载Artifact 16832523646，提取APK 9,051,511 bytes，SHA-256 e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317，与构建记录一致。上传既有Drive发布目录，文件名明确标记离线只读审核、非正式发布，文件ID 1mGGc-TpsNut2kEk8eNgWtTCdtBKUI8vj，目录回读大小一致。新增 scripts/review_device_smoke.py 和 .github/workflows/review-emulator.yml，使用API35模拟器对固定审核APK执行启动、角色切换、商城滚动、后台恢复、横屏、字体放大并保存合成示例截图/帧时间。首轮Run 49441465807在APK路径校验前失败：下载工具额外嵌套Artifact名称目录，并非APK启动错误。已设置merge-multiple:true（提交cc8f77936cb746071e0ee297618c10e86b02b023）；第二轮Run 49441617493已触发，尚未取得最终通过证据。真机帧率、IME、实际视觉和双端生产联调仍未验收。没有生成新APK、没有部署、没有修改main。


## 2026-12-15｜Android 35模拟器只读预览验收

### Run 49441617493：通过
- 使用固定Artifact 16832523646，不重新构建APK；下载后对app-debug.apk执行SHA-256校验，结果与构建时的 `e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317` 完全一致。
- Android 35 / Pixel 6 / x86_64模拟器成功安装并启动独立.review只读预览包。
- 实际脚本完成管理端/陪玩端切换、商城页导航、5次列表滑动、HOME后台切出后恢复、横屏、系统字体1.3倍。
- 所有断言通过；Artifact 16833831404包含7张模拟器PNG截图、对应UIAutomator XML及gfxinfo。
- 已检查截图：预览横竖屏均可显示主界面；此证据只代表CI模拟器，不等同真实手机审美验收。

### 性能数据的限制
- 原脚本将角色切换、商城导航、滚动、后台恢复、旋转、字体变化和截图全部合并采样：101帧、89帧janky（88.12%）、P50 65ms、P90 150ms、P99 650ms。
- CI运行在headless Android Emulator / SwiftShader软件渲染环境，统计区间混合自动化操作与截图开销，不能直接作为真实设备帧率结论；但该数据也不能被描述为60fps通过。
- 后续脚本改为按角色切换、商城导航、滚动、键盘交互分段记录gfxinfo，并新增费用输入框的键盘弹出、文本输入和收起检查。

### 新一轮测试
- 脚本提交：`6f5a8ae00347aeb45f60addd4af54a17e486bf5f`。
- CI Run：`49444427585`；本节更新时已完成APK下载、SHA校验和KVM准备，模拟器交互步骤仍在运行。
- 该脚本不修改APK和业务逻辑，只扩充只读UI验收；待Run完成后读取实际日志与截图，不能预先记为通过。

### 阶段边界
- 阶段07仍为92%，07.6仍未关闭。
- 真实vivo PD2551 / Android 16的动画帧率、长列表滚动、输入法遮挡、横竖屏、字体放大、后台恢复及视觉审美仍需真机验收。
- 不合并main、不部署、不修改生产数据库、不生成正式发布APK。


### 键盘专项CI失败与诊断增强（2026-12-15）
- Run 49444427585：APK下载、SHA校验、安装启动及此前角色切换/商城/滚动/后台恢复/横屏步骤完成；失败点为脚本未能在点击“费用”后找到“陪玩费与心愿本金”文本。
- 当前日志未发现AndroidRuntime崩溃；失败只证明页面可见性断言未满足，尚不能确定是点击定位、横屏滚动位置、页面切换时序或Compose语义文本暴露问题。
- 已检查失败Artifact 16834243262：包含失败前截图与XML；横屏截图显示应用仍在首页，故需要在点击后保存诊断画面，而不是推测原因并修改业务UI。
- 脚本提交 `18236b73f969b44abda000099f4caa06266029a1`：增加页面等待、回顶滚动、点击后截图/XML与可见文本输出。
- 新CI Run 49445415307已排队；待读取该次截图与日志后确定是否需要修复UI代码或仅调整自动化定位。
- 阶段07仍92%，键盘/IME和真机60fps仍未验收。


### 横屏页面主体空白根因与修复（2026-12-15）
- Run 49445415307失败后下载并检查Artifact 16834079547：06-landscape.png中首页Tab选中但主体空白；07-fee-after-tab.png中费用Tab已selected=true，主体依旧空白。UIAutomator XML显示Tab父节点选中状态变化，故不是点击没有触发。
- 横屏时固定头部、审核提示、角色操作行、TabRow以及消息/结算转盘两个独立快捷按钮占据几乎全部可用高度，AnimatedContent拿不到有效主体空间；竖屏商城截图则能正常显示页面主体。根因定位为横屏响应式布局高度塌缩。
- 修复提交 `c10f55d199c3105531a168e7fff3636654af8944`：横屏标题/版本说明合并紧凑行；隐藏重复消息/结算快捷入口（导航Tab仍在）；缩小横屏间距，为页面主体留出高度。无功能删除、无服务端业务改动。
- Kotlin编译Run 49446402437成功。
- 新回归workflow提交 `0776cdfc076524709092ea2e23fff8f506cefccf`：每次从当前commit重新构建.review APK，校验包名与签名，随后在Android 35 Pixel 6模拟器执行冒烟与键盘测试；不再复用旧APK。
- 测试脚本提交 `780100052c3dc38e56ff15df0b7669239669491a`：费用表单输入字段在首屏不可见时先滚动至可见位置再聚焦。
- 新回归Run `49446518389`正在运行；需等新APK截图与键盘结果后才能判断修复通过。
- 阶段07仍92%，横屏、IME和真机60fps验收未关闭。


### 横屏主体恢复及费用输入框滚动定位（2026-12-15）
- Run 49446518389的当前源码.review APK已在模拟器中显示横屏首页主体和费用页主体；Artifact 16836592041的06-landscape.png、07-fee-after-tab.png证明此前页面空白问题已修复。
- 该Run失败于“Fee amount field is not reachable in landscape”，并未执行键盘验证。截图显示费用页内容LazyColumn确实可滚动，金额输入框在当前首屏下方；原脚本从y=1010（接近系统底部手势区）发起滑动，07b截图与XML中的内容位置几乎不变，说明脚本滑动未命中实际内容滚动区。
- 新脚本提交 `b15dcf30606afc56e8298598b20f3578b58f8fb6`：从UIAutomator层级中选择最大scrollable节点，按其真实bounds计算滑动坐标，最多滚动3次，留存每次截图，确保输入框可见后再点击。
- 为避免竖屏视觉回归，标题仅在横屏改为横排紧凑；竖屏仍保留标题与副标题上下排列。提交 `614e1f257e2a18c6d6ea7a4f08d2cfd80fb670a8`，Kotlin编译Run 49446929707与APK构建/签名Run 49446929677均通过。
- 当前源码 + 新滚动脚本回归Run `49447371188`正在执行；键盘弹出、输入、收起尚未验收。


### 横屏费用表单与键盘专项通过、IME遮挡继续修复（2026-12-15）
- Run 49447371188通过：当前源码.review APK构建、包名 `.review`、APK v2签名、Android 35 Pixel 6模拟器离线启动、角色切换、商城导航、滚动、后台恢复、横屏、费用页、金额输入框滚动定位、键盘弹出/输入1234/收起、字体1.3倍均通过。Artifact APK 16835729517；证据Artifact 16836382900。
- 视觉复核08-keyboard-open.png发现真实IME缺陷：键盘弹出时，顶部审核提示、角色操作行与TabRow仍占据纵向空间，输入框被挤到键盘后方；09-keyboard-dismissed.png可见1234、金额及创建账单按钮。故原先只检查“IME已弹出”的断言不足，不能宣称IME遮挡通过。
- 该Run分段gfxinfo：角色切换20帧/18 janky；商城导航13帧/13 janky；商城滚动67帧/63 janky；键盘交互154帧/138 janky（P50 81ms/P90 150ms/P99 250ms）。环境为headless SwiftShader模拟器，结果仅作诊断，不能宣称真机60fps。
- 修复提交 `f6082702a48337b6f83a640af69e71051cac8f7f`：使用WindowInsets.ime识别键盘状态；IME显示时切换紧凑顶栏，隐藏重复预览提示/通知/刷新退出行/TabRow/快捷入口，保留应用只读标识和当前角色，扩大焦点页面空间。
- 测试脚本提交 `53618f20cd9c334695d713dcd8b5bf9d921202eb`：键盘打开时断言“应付费用”仍可见；输入1234后断言值可见；键盘收起后断言“创建账单”可见。
- 新回归Run 49448246754与49448274398、Kotlin编译Run 49448246728、开发APK构建Run 49448246702正在运行。
- 阶段07仍92%；IME、真机帧率/滚动/视觉审美尚未最终验收。


### IME回归的横屏前置条件失败（2026-12-15）
- 两次IME紧凑布局回归Run 49448246754/49448274398均在点击费用Tab前失败，原因不是页面路由：Artifact 16837206646的06-landscape.png为1080x2400 portrait，UIAutomator XML rotation=0，导航只显示前四个Tab，所以脚本找不到“费用”。
- 当前CI Android 35模拟器未响应仅写入 `settings system user_rotation=1` 的旋转命令。新增 `wm user-rotation lock 1` 与实际根节点宽高断言，避免在未进入横屏时继续执行费用页/IME测试。
- 脚本提交 `20a4045798d2b7dbb7b7ce00c30ce577256fc831`；后续必须先验证width>height，再点击费用Tab；最后锁回portrait并验证height>=width。
- IME紧凑布局代码提交f608270已通过Kotlin编译Run 49448246728和Android开发APK构建Run 49448246702；尚无有效IME通过证据。


### 方向断言脚本自身错误已修正（2026-12-15）
- Run 49448947420通过APK构建/签名并执行到方向断言，但失败信息为“Cannot read emulator display bounds”。根因是UIAutomator XML的hierarchy根节点有rotation属性，而屏幕bounds在第一个子node，脚本读取了错误层级；不能据此判断wm旋转命令失败。
- 提交 `28108d7830c07bf08ef9c060a162c5f60b56a4b5`修正为从首个node读取bounds，再以width>height断言landscape；恢复portrait时以height>=width断言。
- 新回归将验证旋转锁是否实际生效，之后才进入费用Tab、输入框和IME专项。


### IME截图复核及键盘收起后按钮滚动验收（2026-12-15）
- Run 49449576433的Evidence Artifact 16836958684已下载并检查。06-landscape截图为2400×1080，UIAutomator rotation=1；横屏前置条件现在通过。
- 08-keyboard-open.png：紧凑顶栏工作，金额字段“应付费用（分，100分=1元）”与输入框显示在数字键盘上方；XML bounds为字段label [254,332][665,378]、EditText [212,334][2316,502]。IME遮挡缺陷在该CI模拟器样本下已获得修复证据。
- 08b-keyboard-typed.png与XML：EditText text=1234、focused=true，字段仍可见。键盘弹出及输入阶段通过。
- Run失败于键盘收起后立即要求“创建账单”按钮可见。FeeIntro整个Panel是LazyColumn中的一个item，按钮在金额输入字段之后；脚本此前停在字段可见处，未滚动到Panel尾部，也未在Back后截图或确认IME隐藏。因此当前不能把它归为应用Bug。
- 提交 `58ec45211444dcef27039a24cde85e556edb1693`新增按Back后的截图、IME隐藏断言、1234保留断言，并在必要时继续向上滑动真实LazyColumn至“创建账单”按钮；最多3次，每次保存证据。
- 正则额外转义修复提交 `dacff803e5290c9d3f888dac4d704c1dbdab81a4`。下一轮需确认IME真正收起、值保留及按钮可达；之后再做真机验收。


## 2026-12-15｜IME全流程模拟器回归通过（Run 49453196678）
- 最新成功Run：`49453196678`，提交 `dacff803e5290c9d3f888dac4d704c1dbdab81a4`。步骤全部成功：从该commit构建独立.review离线APK、包名校验、APK v2签名验证、Android 35 Pixel 6模拟器交互、APK和证据Artifact上传。
- 最终日志输出PASS：offline launch、admin/player role switch、shop navigation、scrolling、HOME resume、landscape、fee-field keyboard open/type/dismiss、font scale。
- 审核APK Artifact：`16839421724`（ZIP 8.65MB，保留至2027-03-15）；解压后APK SHA-256：`c6741c05fea8cbabd571110b591a7b38626148886c9b2a0dbea3647418e4e163`；包名 `top.jianpushibie.wishplanet.review`，versionName `0.16.0-dev-review`，v2签名通过。证据Artifact：`16839421727`（3.32MB）。
- Artifact 16839421727已下载复核：08-keyboard-open截图与XML确认IME弹出时金额字段在键盘上方可见；08b-keyboard-typed确认EditText text=1234；09-keyboard-dismissed-before-scroll确认按Back后键盘已收起、1234保留；09b-fee-submit-scroll-1/09-keyboard-dismissed确认继续滚动后“创建账单”可见；10-font-scale确认字体1.3倍后页面可显示。
- 本轮还验证横屏尺寸2400×1080、UIAutomator rotation=1，横竖屏切换与后台恢复、管理/陪玩切换、商城导航和滚动均通过。模拟器成功不等于用户vivo PD2551真机验收。
- 分段gfxinfo仍有很高janky比例（role-switch 15/16、shop-navigation 7/8、shop-scroll 54/58、keyboard-interaction 134/146）。CI使用headless SwiftShader软件渲染，且区间包含系统动画/测试操作；只能作为诊断线索，不能认定真机性能，也不能宣称60fps通过。需要真实vivo设备采样与视觉验收。
- 本轮仅测试脚本修改，无生产业务逻辑变更；无main合并、无部署、无生产数据库修改。阶段07仍92%，项目累计88.72%；阶段08未开始。


## 2026-12-15｜转盘绘制层缓存优化（待CI验证）
- 修改 `WheelMotion.kt`，提交 `9f90bf3ce2fb1ac7ab47f82a7fc618f8318b7c3b`：将转盘扇区、文字、中心圆盘放在独立Canvas graphicsLayer内，只更新rotationZ图层变换；固定指针独立绘制，不随转盘旋转。目标是避免每个动画帧重新绘制全部扇区与文字；服务端结果、角度、奖项索引和概率均未改变。
- 新触发CI：Kotlin compile Run `49454357835`、Android development build/后端合同检查 Run `49454357807`、当前commit独立.review APK模拟器回归 Run `49454357798`。等待编译、签名和模拟器截图结果；在结果通过前不标记优化验收完成。
- 此项不构成60fps结论；CI SwiftShader性能指标仅诊断，最终仍需vivo PD2551/Android16真机帧率与视觉验收。


## 2026-12-15｜转盘图层状态隔离与完整模拟器证据
- Run `49454357798`（commit `9f90bf3ce2fb1ac7ab47f82a7fc618f8318b7c3b`）最终成功。Android 35 / Pixel 6 isolated .review APK交互通过：offline launch、管理/陪玩切换、商城导航、滚动、HOME恢复、横屏、费用字段IME弹出/输入1234/收起、字体1.3倍。APK包名 `top.jianpushibie.wishplanet.review`、versionName `0.16.0-dev-review`、v2签名通过。审核APK Artifact `16840111357`，SHA-256 `bbf82ea360f62080ed2e26fdc2569950cad232adc2ac32c4807ecd256a636bbe`；证据Artifact `16840310937`。
- 已下载并逐张检查Artifact 16840310937：管理/陪玩首页、横屏、键盘打开时金额输入框可见、输入1234、键盘收起后值保留及“创建账单”可见、字体1.3倍截图均已生成。该轮没有转盘页面/转盘动画截图，因为原测试脚本没有覆盖该路径。
- 同轮SwiftShader headless gfxinfo：role-switch 14帧/13 janky（92.86%，P50 61ms）；shop-navigation 13帧/12 janky（92.31%，P50 109ms）；shop-scroll 65帧/56 janky（86.15%，P50 73ms）；keyboard-interaction 170帧/145 janky（85.29%，P50 69ms、P90 150ms、P99 350ms）。该CI环境的UI线程/issue draw command与Missed Vsync均很高，且使用软件渲染，数据仅用于诊断，不代表真实手机性能，不可据此宣称真机60fps通过。
- 对转盘继续做了第二轮代码审查：仅把角度Float传给graphicsLayer仍会因父层读取Animatable.value导致每帧重组。已将WheelGraphic改为接收State<Float>，在graphicsLayer lambda内部读取angle.value；WheelResultDialog使用remember(rotation){rotation.asState()}，SettlementSpinHeader与ChoiceWheelPanel传入稳定0f状态。扇区、文字和Paint绘制内容与角度更新解耦。
- 中间提交 `7b4927389dd8709e2c952fac92d81bc2fae25371`和 `3219f755ccf566cf436e4484215eb6683e8cea45`因遗漏ChoiceWheel/SettlementSpin两个静态调用点而编译失败，日志明确为Float与State<Float>参数类型不匹配；已全部修正。最终完整调用点提交 `4d9aea2c8029389d93222a1058f65e5537dd5d51`的Kotlin compile-only Run `49455236808`成功，Android development build Run `49455236766`成功（BUILD SUCCESSFUL in 41s，v2签名通过，Artifact `16838604123`）。
- 为真实覆盖转盘动画，在仅限 `.review` 包的只读预览页（结算转盘Tab）增加“本地转盘动画预览”按钮，直接展示合成WheelOutcome，不调用服务端、不写入账本、不发放奖励；正式包该按钮不会显示。提交 `94145c5bb57e2bd8903bb79bd91a4662e0436d53`。
- 自动化脚本新增横向TabRow滚动定位、结算转盘动画中/结束截图、玩法转盘静态截图及wheel-animation gfxinfo采样。提交 `881f1261edcc9b60655c9ac193c6ad82f17bdd4d`初版正则转义多一层，随后提交 `5eefffc301320df82731a75a6db443c87fb35d0a`修正。当前最新模拟器回归Run `49455551301`正在运行；最终需以该Run的截图与日志确认动画路径通过，不能把之前未覆盖转盘的Run当作转盘动画验收。
- 真机vivo PD2551/Android16仍未实测；阶段07仍92%，项目累计88.72%；未合并main、未部署、未修改生产数据库、未发布正式APK。


### 转盘自动化回归启动等待诊断（2026-12-15）
- 扩展轮盘覆盖的早期Run `49455500361`在到达转盘前失败：TabRow候选bounds未识别；根因为初版辅助函数的正则写成双反斜杠，提交 `5eefffc301320df82731a75a6db443c87fb35d0a`已修正。
- 随后Run `49455551301`在启动后立即断言“切换陪玩端”时失败，之前只等待固定2秒，且未保存失败画面，尚不能判定应用Bug。提交 `d522c328bf5c4012cdf69113cbf11ca2251aa4a4`将首屏改为最多等待8秒，并在失败时保存首屏截图与可见文本诊断。
- 最新回归Run `49456091274`已完成当前commit的.review APK构建、包名/签名校验并进入Android 35模拟器交互；待确认首屏启动、横向TabRow导航、转盘动画和静态玩法转盘截图。


### 转盘动画测试断言修正（2026-12-15）
- Run `49456091274`已通过APK构建、.review包名和签名验证，并通过首屏等待及横向TabRow导航，到达本地转盘动画按钮。
- 失败断言为“转盘旋转中”未在3秒内被UIAutomator捕获。该文字是动画期间的短暂状态，按钮点击helper还固定等待0.8秒，UI dump可能在2.4秒动画结束后才读到文本；因此该失败不足以证明弹窗未打开或动画代码有Bug。
- 已将测试改为快速点击并检查整个动画周期持续存在的弹窗标题“幸运转盘”，立即截图，再等待最终结果“本地转盘预览完成”；新增tap_fast并修正其bounds正则。提交 `db0f1d1d0bf8d04c02f73a955eca414aef35be77`及正则修正 `4d6dcaaf6bcaece77ee4952e173e149d52aaf78d`。
- Run `49456721619`为正则修正前的中间提交回归；最新包含正则修正的Run `49456747553`待确认转盘动画弹窗、完成状态、静态玩法转盘截图与gfxinfo结果。


## 2026-12-15｜转盘专项视觉修复与完整模拟器回归
### 修复
- WheelMotion.kt：扇区与中心圆盘在graphicsLayer内旋转；文字拆为独立轻量Canvas，文字位置随转角绕行，字形保持正向；固定指针不参与旋转。未改变服务端返回奖项、概率、角度索引或业务状态。
- ChoiceWheel.kt、SettlementSpin.kt：静态轮盘改为居中230dp正方形，修复原先轮盘尺寸挤压下方说明的问题。
- 仅.review包显示“本地转盘动画预览”入口；本地合成WheelOutcome，不发网络请求、不记账、不发奖，正式包不显示。
### 验收
- Run 49459066474 / commit 77aa154bd1c8541de92cb22a027a17ab9be20997全绿。覆盖offline launch、role switch、shop navigation、scrolling、HOME resume、landscape、wheel animation completed、choice wheel、fee-field keyboard open/type/dismiss、font scale。
- APK Artifact 16842133868；package top.jianpushibie.wishplanet.review；versionName 0.16.0-dev-review；v2签名通过；SHA-256 91933bd62ddc195a5ec006ca70a587aea01ed6434e1910ff860f55270e6fea47。
- Evidence Artifact 16842437292。06b截图确认“积分 +3”落在固定指针下方且文字正向；06c截图确认玩法轮盘居中、说明无重叠。此前Artifact 16840892853录屏抽帧确认轮盘动画中确实发生旋转，且标签正向；中间Run失败原因为XML证据写入器错误，不是应用崩溃。最终脚本已改用ET.ElementTree.write并成功完成全流程。
### 性能限制与剩余工作
- 最终CI SwiftShader wheel-animation采样51/51 janky、P50 200ms/P90 500ms/P99 700ms；该数据受headless软件渲染及录屏影响，不能作为真实手机性能结论。不得宣称60fps通过。
- 真实vivo PD2551/Android16的视觉、帧率、长列表滚动、IME、横竖屏、字体放大、后台恢复仍待真机验收。阶段07保持92%，项目88.72%；不合并main、不部署、不修改生产数据库。



## 2026-12-15｜ANR恢复脚本修复与Run #38全流程通过
- Run #37 `49466185790`在Android模拟器交互阶段失败。日志显示ADB连接短暂异常，随后首屏控件“切换陪玩端”未被识别；APK构建、包名及签名检查成功。不能据此判断应用崩溃。
- 提交 `d0844567fcae06079c5ccc70547fdb2cb127dae0`修复启动验收脚本：首页控件连续3次检测后确认；调整Pixel Launcher ANR恢复动作顺序；直接通过Activity组件启动；角色切换使用包含文本匹配。
- Run #38 `49466942671`成功：独立.review APK构建、包名与v2签名、Android 35 Pixel 6交互、转盘录屏/未录屏、玩法转盘、费用IME输入与收起、横竖屏、字体1.3倍及后台恢复全部通过；APK和证据Artifact上传成功。
- APK Artifact `16845590925`，SHA-256 `fe0ce2c6709eebdd416c347250a41492285a53f63895e69ae12f0c6974c02ddb`；Evidence Artifact `16844274544`。review包只读、离线、本地示例数据，不连接API，不可作为正式包。
- 性能诊断仍不通过60fps：headless SwiftShader gfxinfo角色切换14/14、商城导航13/13、商城滚动52/55、未录屏转盘39/40、键盘交互235/250为janky；Perfetto出现约319ms的Choreographer/traversal峰值。此数据受CI软件渲染和测试操作影响，不能代表真实设备，但必须如实保留为诊断警报。
- 阶段07继续保持92%，阶段07.6真机视觉、帧率、滚动、IME、横竖屏、字体与后台恢复验收未完成；不合并main、不部署、不改生产数据库、不生成正式release APK。

## 2026-12-15｜顶部区域折叠滚动修复与模拟器视觉验收
- 用户真机截图确认：页面上滑时应用标题、预览提示、角色操作行及消息/免费转盘快捷入口仍固定在顶部，导致内容可视高度过小、页面显得拥挤。
- 源码提交 `099d8483470c92a4bc02d459806501bda46fdd9a`（`fix(ui): collapse preview header with page scrolling`）：在主页面接入NestedScrollConnection；上滑先收起完整顶部标题/预览状态/角色与操作区，下滑在内容回到顶部后恢复；TabRow保留为固定导航，键盘和方向切换时重置折叠状态；顶部状态提示压缩为单一只读标识，消息与免费抽奖快捷入口合并为一行。业务规则、奖励概率、账本及API合同未改。
- 自动化测试提交 `49e3bfd86992cf549ad9a202086a0884abff9aba`：新增可视区域检查与上下滑动测试。Run #40 `49474035570`成功，证据截图 `05b-header-expanded.png` 与 `05c-header-collapsed.png`确认展开时完整显示、上滑后标题/预览/操作区完全收起、TabRow仍固定可用。Run日志输出完整PASS；横竖屏、费用IME输入/收起、角色切换、转盘动画和玩法转盘回归均通过。
- Kotlin compile-only Run #70 `49473951897`成功；Debug APK构建/签名Run #23 `49473951967`成功；Run #40 APK构建、包名和v2签名、模拟器交互、Perfetto分析、Artifact上传全部成功。
- 新审核APK Artifact `16849755145`，SHA-256 `60bfa90a1da34d4048f642cf1a358329a46083aade7527076a8052c35a3549f3`，包名 `top.jianpushibie.wishplanet.review`，versionCode 16，versionName `0.16.0-dev-review`；证据Artifact `16847794976`。仍为离线只读示例包，不连接服务器，不提交真实业务。
- CI headless SwiftShader帧统计仍显示较高jank（角色切换94.74%、商城导航85.71%、商城滚动91.67%、转盘92.98%、键盘83.96%），Perfetto存在约247ms Choreographer/traversal峰值。该环境为软件渲染和模拟器，不代表vivo真机帧率；不能宣称60fps通过。需真机复测。
- 当前分支HEAD已继续到 `f3fd64dd55f77d3dbd26df5dfa40f703b389c568`（仅将自动化手势距离调整为完整折叠动作；Run #41复测仍在执行）。阶段07维持92%、项目累计88.72%；真机视觉/60fps/滚动/IME/方向/字体/后台恢复仍待vivo PD2551验收。未合并main、未部署、未改生产数据库、未发布正式release APK。

## 2026-12-15｜Run #41最终复测通过与Codex交接基线
- 最新代码/测试基线：Run #41 `49474426206`，head `f3fd64dd55f77d3dbd26df5dfa40f703b389c568`；GitHub Actions结论success，所有步骤完成。该Run之后分支只追加了检查点/工作日志/阶段文档，不改变APK所含Android源码与测试脚本。
- 当前分支HEAD（含本次文档修订前）：`c5a766625c4a03a000ad936f56535cbdcec074cf`。当前Android UI修复提交仍为 `099d8483470c92a4bc02d459806501bda46fdd9a`，折叠测试脚本最新提交 `f3fd64dd55f77d3dbd26df5dfa40f703b389c568`。
- Run #41完成：Gradle `BUILD SUCCESSFUL in 57s`；包名 `top.jianpushibie.wishplanet.review`、versionCode 16、versionName `0.16.0-dev-review`；APK v2签名验证成功；模拟器交互PASS（离线启动、管理/陪玩切换、商城导航、滚动、HOME恢复、横屏、录制/未录制转盘动画、玩法转盘、费用输入框IME弹出/输入/收起、字体放大）。Run日志明确说明gfxinfo仅诊断，真机FPS和视觉验收仍单独处理。
- 最新审核APK Artifact：`16849396229`；ZIP digest `sha256:902698deaa59578cb065bd5158027c6de30934c866b35f0cffec64efd7f0d767`；ZIP内APK SHA-256 `94d4bc8f60198cceec7a8cee78312f8c1a96c045c6885dd7c74d446192f17242`；APK文件9,084,279 bytes。证据Artifact：`16849401209`，共56个文件，包含截图、UIAutomator XML、Perfetto trace及gfxinfo分段报告。Run URL：https://github.com/lingdu257/wish-planet/actions/runs/49474426206。
- 05b/05c截图确认：首页测试页顶部展开时显示完整，向上滚动后标题/预览/操作行全部收起、TabRow仍固定。注意：当前自动化折叠断言是在“首页”Tab验证，尚未针对用户原截图中的“结算转盘”页及“真心话·老板提问”卡片做专门布局/审美验收；Codex接手后必须补这项页面级验证，不能把首页通用折叠测试等同于目标页视觉验收。
- 最新SwiftShader CI分段性能诊断（仅软件渲染模拟器，绝非真机FPS）：角色切换12帧/11 janky（91.67%，P50 61ms/P90 300ms/P99 400ms）；商城导航10/10（100%，P50 150ms）；商城滚动48帧/47 janky（97.92%，P50 133ms/P90 150ms/P99 400ms）；未录制转盘42帧/41 janky（97.62%，P50 125ms/P90 300ms/P99 450ms）；键盘交互273帧/252 janky（92.31%，P50 93ms/P90 200ms/P99 400ms）；录制转盘31帧/30 janky（96.77%，P50 150ms/P90 250ms/P99 350ms）。这些数字受headless SwiftShader、自动化输入、录屏、系统动画和CI资源影响；既不能当作真实设备帧率，也不能隐瞒其诊断异常。必须在vivo PD2551/Android16真机重新测量并按trace定位。
- 仍未完成：真实vivo设备视觉审美验收、60fps/掉帧、长列表滚动、连续Tab切换与动画、目标“结算转盘+真心话”页排版、IME、横竖屏、字体放大、后台恢复及真实双端联调。阶段07保持92%，项目累计88.72%，阶段08为0%。
- 安全边界继续有效：不合并main、不部署、不改生产数据库、不生成正式release APK；审核包为独立.review包、本地示例数据、离线只读，不能用作正式发布包。所有随机结果、概率、积分、预算、奖励和订单必须由服务端决定，客户端动画仅展示服务器结果。
