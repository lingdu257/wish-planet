# 当前项目检查点｜心愿乐园
2026-12-15：阶段01–06全部完成；阶段07进行中92%；项目累计88.72%。
- 当前工作分支：work/phase-07-ui-qa-20261215-r2
- 阶段07基线：阶段06检查点 ceeeb9356abef8410fec531c580bbc948e3cf238。
- 最新代码/测试提交：77aa154bd1c8541de92cb22a027a17ab9be20997；最新转盘UI源码提交：WheelMotion 24763eec6e0ff52f6eaafa17c820b510b877af70、ChoiceWheel e9893931f9fe2b95e5c755f1f67b3c827b2bf298、SettlementSpin fbae56b7636e3f9bfacc07884b12dfbd2bf8a509；其后仅更新了CURRENT_CHECKPOINT、PHASE_07_UI_QA和WORKLOG文档。
- Android Kotlin compile-only：BUILD SUCCESSFUL in 21s（Run 49437956073）；只编译源码，无正式APK。
- 后端回归：156 passed、1 warning（Run 49437227726）；阶段07未修改后端业务规则。
- 第一版审核APK（Artifact 16833300283）未隔离、连接现有API，已标记作废，禁止安装。最新安全只读预览APK：Run 49439896109，Artifact ID 16832523646；applicationId独立追加.review，应用名“心愿乐园·只读预览”，本地示例数据，不登录、不联网、不写入任何业务数据；Debug APK BUILD SUCCESSFUL in 36s，apksigner v2验证通过；SHA-256 `e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317`；ZIP约8.65MB，2027-03-15到期。
- 已完成：主导航无淡入淡出的双向spring位移；列表稳定key与切页滚动重置；全局IME避让和adjustResize；战绩额外区spring展开/收起；Wheel Paint复用；最多6路并发快照加载；HTTP 403/404/405/410明确拒绝；纪念册历史惰性列表。
- 已通过Android 35 Pixel 6模拟器只读预览冒烟测试（Run 49441617493）：APK哈希校验、安装启动、管理/陪玩角色切换、商城导航、5次滚动、HOME后台恢复、横屏、字体1.3倍均通过；证据Artifact 16833831404，包含7张模拟器截图、UI XML与gfxinfo。
- 性能限制：该次聚合gfxinfo统计101帧、89帧janky（88.12%）、P50 65ms、P90 150ms、P99 650ms。统计跨越页面操作、截图、滚动、旋转与字体缩放，并使用CI SwiftShader模拟器；不能据此判断真实手机帧率，但绝不能标记60fps通过。已追加按操作分段采样与费用输入法测试脚本。
- 最新UI代码提交：614e1f257e2a18c6d6ea7a4f08d2cfd80fb670a8（横屏紧凑标题、竖屏原样保留）；Kotlin编译Run 49446929707成功，Android开发APK构建/签名Run 49446929677成功。最新UI测试脚本提交：dacff803e5290c9d3f888dac4d704c1dbdab81a4，包含最大滚动容器真实bounds滑动、IME期间字段/输入值可见断言、IME收起后状态与输入值保留断言、必要时滚动到创建账单按钮、wm user-rotation锁定及方向断言。当前源码模拟器回归Run 49447371188已全绿：横屏首页/费用页、动态滚动到金额字段、数字键盘弹出、输入1234、键盘收起、返回账单按钮、字体1.3倍均通过。截图复核发现键盘弹出时顶部导航仍遮住输入框，已提交IME紧凑模式修复f608270，并新增“键盘打开时字段仍可见/输入值可见/收起后按钮可见”断言53618f2；新CI 49448246754/49448274398均失败于横屏切换后未显示“费用”Tab；Artifact 16837206646的06-landscape截图/XML显示设备仍为portrait(rotation=0)，并非IME修复导致导航隐藏。脚本20a4045已调用wm user-rotation lock，但其方向断言错误地从hierarchy根节点读取bounds（bounds实际位于第一个node），因此在旋转校验本身报错。已提交28108d7改为读取首个UIAutomator node的bounds，并保留rotation诊断。
- 阶段07待完成：新一轮键盘CI结果；真机截图、实际帧率/掉帧、长列表滚动、IME遮挡、横竖屏、字体放大、后台恢复与账号切换验证。模拟器通过不能替代真机验收。
- 阶段07仍按92%记录；项目累计：01–06合计74%，07为16%×92%=14.72%，08为0%，总计88.72%。
- 审核APK是Debug签名，非正式发布包；预览包使用本地示例数据，完全不连接API，所有业务提交被拦截；可安全切换管理端/陪玩端、滚动、打开菜单和输入框。
- 不生成正式APK、不部署、不修改生产数据库、不合并main；阶段08再做正式安全审计、部署、release签名APK和回滚。
- 主分支误写文件已立即删除回滚：main新增PHASE_06_ADMIN.md的提交84529c356d8d0f124c6337433e6a15840d9fe382，随后删除提交8cbf7531d0b50562a30dda7d89996c1424dbd6ff；与原main基线比较files=[]，树内容恢复，阶段06功能代码未合并main。详见WORKLOG.md。
- 下一步：CI横竖屏、IME、输入值保留、按钮可达、字体1.3倍及后台恢复均已通过；重点转向真实vivo PD2551/Android16的视觉、动画帧率、滚动与连续切换验收。继续审查转盘/成长空间绘制和长列表性能，不以SwiftShader数据替代真机结论。
- 恢复工作先读 PROJECT_ROADMAP.md、PHASE_07_UI_QA.md、WORKLOG.md、OPEN_DECISIONS.md。

## 2026-12-15｜阶段07续接：审核包交付与模拟器验收
重新读取r2检查点，保留阶段07 92%、项目88.72%；没有重复执行阶段06或修改生产业务代码。下载Artifact 16832523646，提取APK 9,051,511 bytes，SHA-256 e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317，与构建记录一致。上传既有Drive发布目录，文件名明确标记离线只读审核、非正式发布，文件ID 1mGGc-TpsNut2kEk8eNgWtTCdtBKUI8vj，目录回读大小一致。新增 scripts/review_device_smoke.py 和 .github/workflows/review-emulator.yml。首轮Run 49441465807在APK路径校验前失败：下载工具额外嵌套Artifact名称目录，并非APK启动错误。已设置merge-multiple:true（提交cc8f77936cb746071e0ee297618c10e86b02b023）；Run 49441617493完整通过Android 35 Pixel 6模拟器冒烟测试，生成Artifact 16833831404。截图和XML已检查。聚合gfxinfo显示高jank，但测量混合了截图/页面操作/旋转和SwiftShader环境，不能作为60fps验收。随后提交6f5a8ae扩展键盘与分段性能测试；Run 49444427585因费用页内容可见性断言失败（未发现崩溃证据），提交18236b73增加页面等待、回顶滚动和诊断截图；Run 49445415307已排队。真机帧率、实际视觉和双端生产联调仍未验收。没有生成新APK、没有部署、没有修改main。


## 2026-12-15｜键盘专项CI首次失败与诊断增强
Run 49444427585已完成但失败于“Fee page did not open in landscape”断言；APK下载、SHA校验、模拟器安装和此前角色切换/商城/滚动/恢复/横屏步骤已完成。当前证据尚不能区分点击未触发、页面滚动偏移或UI语义节点未按精确字符串暴露；日志未发现AndroidRuntime崩溃。提交18236b73为脚本增加页面等待、回顶滚动、点击后截图/XML和可见文本诊断；Run 49445415307排队中。未改业务源码、未重建APK、未部署或修改main。


## 2026-12-15｜横屏页面主体高度塌缩：已修复并等待新APK回归
- Run 49445415307失败日志输出的可见文本仅含页面外壳和导航，未出现页面主体。下载并检查Artifact 16834079547的截图/XML：06-landscape为横屏首页主体空白；07-fee-after-tab中费用Tab节点selected=true，但AnimatedContent页面主体仍无可见节点。由此确认Tab事件已触发，问题在横屏布局空间不足，不是费用点击坐标/业务路由。
- 代码修复提交 `c10f55d199c3105531a168e7fff3636654af8944`：新增横屏识别，标题与版本信息合并紧凑行；横屏隐藏冗余消息/结算转盘快捷按钮（对应导航Tab仍保留，功能未删除）；缩短横屏间距，释放主体页面高度。
- Kotlin源代码编译Run 49446402437成功。
- 重新设计review-emulator workflow：提交 `0776cdfc076524709092ea2e23fff8f506cefccf`，不再下载旧固定APK，而是在当前commit重新构建独立.review离线预览APK，验证applicationId与签名，再运行Android 35 Pixel 6模拟器并上传本次APK/证据。
- 测试脚本提交 `780100052c3dc38e56ff15df0b7669239669491a`：费用表单字段不在首屏时先滚动到可见位置，再点击并验证键盘。
- 当前Run 49446518389已用当前源码重建.review APK并确认横屏首页/费用页面主体显示，后续失败在金额输入框可见性：测试滑动从屏幕最底部起手，没有滚动实际LazyColumn内容区。Run 49446929655正在执行保留竖屏标题布局的版本；新脚本Run 49447371188正在执行从UIAutomator滚动容器动态计算滑动坐标的回归。
- 阶段07仍92%，项目累计88.72%；没有合并main、没有部署、没有修改生产数据库、没有发布正式APK。


## 2026-12-15｜横屏页面恢复后继续定位费用输入框
- Run 49446518389已从当前源码构建并签名.review APK，模拟器测试确认横屏首页与费用页主体均可见；不再出现页面空白。失败点移至费用金额输入框可见性断言，键盘尚未开始测试。
- 检查Artifact 16836592041的截图/XML：费用页LazyColumn内容容器可滚动，当前可见到“本应用仅记录外部现金支付及退款”，金额输入框位于更下方；之前脚本从y=1010靠近系统手势导航区起滑，截图前后内容位置未改变，因此不是应用输入框崩溃或IME问题，而是自动化滑动没有命中滚动区域。
- 脚本提交 `b15dcf30606afc56e8298598b20f3578b58f8fb6`：读取UIAutomator中最大scrollable节点的真实bounds，计算内容区域内的滑动起止坐标，最多滚动3次并分别截图后再聚焦金额输入框。
- 竖屏标题恢复为原本上下两行的独立布局，提交 `614e1f257e2a18c6d6ea7a4f08d2cfd80fb670a8`；Kotlin compile-only Run 49446929707成功，Android development build Run 49446929677成功。
- 当前源码新脚本回归Run 49447371188正在执行；Run 49446929655是同一布局代码但旧滚动脚本的前一轮运行，结果仅作诊断。
- 阶段07仍92%，键盘与真机性能未验收；无main合并、无生产部署、无数据库改动。


## 2026-12-15｜当前源码模拟器回归全绿，继续修复IME遮挡
- Run 49447371188（提交b15dcf3）成功：当前源码.review APK构建、applicationId校验、v2签名校验、Android 35 Pixel 6模拟器全部通过。测试覆盖离线启动、管理/陪玩切换、商城导航、列表滚动、HOME后台恢复、横屏费用页、费用输入框滚动定位、键盘弹出、输入1234、键盘收起、字体1.3倍。
- Artifact APK 16835729517，证据Artifact 16836382900。APK SHA-256 `0e839e85d0c5bfd360641009ec250913602c01547c1da317bdc7c0cd9dbeb363`。
- 截图复核发现：键盘确实弹出、1234成功输入、收起后金额与“创建账单”可见；但键盘打开时顶部审核信息、角色行、TabRow占用过多高度，焦点输入框仍被键盘遮住。自动化原断言未覆盖此视觉缺陷，故不能宣称IME通过。
- 性能采样（headless SwiftShader模拟器）：role-switch 20帧/18 janky；shop-navigation 13帧/13 janky；shop-scroll 67帧/63 janky；keyboard-interaction 154帧/138 janky，P50 81ms、P90 150ms、P99 250ms。此为CI软件渲染诊断，不能代表真机帧率；明确未通过60fps验收。
- UI修复提交 `f6082702a48337b6f83a640af69e71051cac8f7f`：读取WindowInsets.ime，键盘显示时收起重复标题/预览提示/通知/角色操作行/TabRow，保留紧凑的“心愿乐园·只读预览”和当前角色，给焦点页面留出高度。
- 测试断言提交 `53618f20cd9c334695d713dcd8b5bf9d921202eb`：键盘打开时必须能看到“应付费用”字段；输入1234后必须能看到输入值；收起键盘后必须能看到“创建账单”按钮。
- Kotlin编译Run 49448246728与开发APK构建/签名Run 49448246702均成功。IME代码f608270编译无误；当前回归因CI脚本未成功切换模拟器方向而中止，尚未真正验证IME紧凑模式。当前回归Run 49449576433已完成APK构建、.review包名与签名校验，正在执行Android 35模拟器交互；方向断言的首个node bounds修正已包含。
- 阶段07仍92%，不合并main、不部署、不改生产数据库、不生成正式release APK。


## 2026-12-15｜IME回归前置条件：模拟器未真正进入横屏
- Run 49448246754与49448274398均在点击费用Tab前失败。检查Artifact 16837206646的06-landscape.png/XML：截图实际尺寸仍为portrait 1080x2400，XML rotation=0；UI只显示首页/商城/心愿/背包等前四个Tab，因此自动化找不到费用Tab。不能将此失败误判为应用Tab路由或IME紧凑模式问题。
- 初步原因是测试脚本仅通过settings写user_rotation，当前CI Android 35环境未实际应用旋转。已提交 `20a4045798d2b7dbb7b7ce00c30ce577256fc831`：同时调用 `wm user-rotation lock 0/1`，并通过UIAutomator根节点bounds断言宽高方向后才执行横屏测试；恢复时同样锁回portrait。
- Kotlin编译Run 49448246728成功；Android开发APK构建/签名Run 49448246702成功。IME紧凑布局源码提交f608270可编译，但尚未经过有效横屏IME验收。
- 新脚本回归由提交20a4045触发，待运行后继续验证键盘打开时字段可见、输入值可见及键盘收起后的账单按钮。


## 2026-12-15｜方向断言读取节点修正
- Run 49448947420失败于新加的方向断言，不是wm旋转命令失败：异常“Cannot read emulator display bounds”。UIAutomator XML结构中 `rotation` 在hierarchy根节点，但屏幕 `bounds` 属性在第一个子node上，之前脚本错误地从hierarchy直接取bounds。
- 已提交 `28108d7830c07bf08ef9c060a162c5f60b56a4b5`：从第一个node读取bounds，保留hierarchy rotation字段用于诊断；继续要求横屏width>height、恢复portrait height>=width。
- 下一轮运行将首次真正确认wm user-rotation lock是否成功，再继续费用页与IME断言。


## 2026-12-15｜IME遮挡通过关键截图，修正键盘收起后的按钮测试
- Run 49449576433已通过APK构建/签名、真实landscape方向断言、费用Tab、滚动到金额输入框、键盘弹出和输入1234。Evidence Artifact 16836958684已下载并检查。
- `08-keyboard-open.png`与XML：IME已弹出，金额输入框label与输入框bounds位于键盘上方；紧凑顶栏仅保留“心愿乐园·只读预览”和“管理端·只读预览”，此前遮挡问题已由截图证明在该模拟器下修复。
- `08b-keyboard-typed.png`与XML：输入值1234存在，字段仍在键盘上方。故键盘打开期间输入框可见与文本输入两项通过。
- 该Run失败点为按Back后立即断言“创建账单”按钮必须出现在当前viewport。FeeIntro把说明、金额字段、金额提示、创建按钮及附加说明放在同一个Panel/LazyColumn item中；测试在金额字段可见时停止滚动，按钮仍在同一可滚动内容的后续位置。之前没有保存按Back后的截图，也未检查IME是否真的隐藏，故不能把失败归因为应用Bug。
- 测试脚本提交 `58ec45211444dcef27039a24cde85e556edb1693`：按Back后先留存 `09-keyboard-dismissed-before-scroll` 截图；显式断言IME隐藏、1234仍保留；若创建账单按钮不在当前视口，则使用真实scrollable bounds继续滚动，最多3次并逐次截图，再断言按钮可见。
- 随后发现新增IME状态正则在Python raw string中多转义了一层，已提交 `dacff803e5290c9d3f888dac4d704c1dbdab81a4`修正为单层正则转义。该脚本提交触发新回归，待读取结果。
- 当前结论：横屏主体、金额字段可见、IME弹出、IME期间输入框可见、输入1234已获模拟器截图证据；IME收起状态、输入值保留、滚动至按钮尚待下一轮确认。真机60fps仍未验收，阶段07仍92%。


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


### 转盘绘制层优化CI进展（2026-12-15）
- 提交 `9f90bf3ce2fb1ac7ab47f82a7fc618f8318b7c3b`的Kotlin compile-only Run `49454357835`：成功。
- 同提交Android development build Run `49454357807`：后端合同检查成功、Debug APK构建成功（BUILD SUCCESSFUL in 51s）、v2签名验证通过，Artifact `16840051185`已生成。
- 同提交独立.review APK模拟器Run `49454357798`：APK构建、.review包名及v2签名均通过；Android 35 Pixel 6模拟器交互步骤仍在运行，尚未得到最终截图/回归结论。
- 因此目前只确认源码编译、APK构建和签名通过；转盘图层变换的模拟器可视验证仍待完成，不能宣称转盘性能已提升或达到60fps。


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


## 2026-12-15｜转盘文字方向/尺寸修复与模拟器专项回归通过
- 转盘文字倒置已修复：WheelMotion.kt将扇区/中心圆盘留在旋转graphicsLayer，文字独立绘制为轻量Canvas层；文字坐标随当前转角移动，但字形保持屏幕正向；固定指针独立于旋转层。角度状态继续由State<Float>提供，graphicsLayer读取旋转值，避免把角度提升为父层每帧重组。
- 两处静态转盘布局已修复：ChoiceWheel.kt与SettlementSpin.kt均将WheelGraphic放入居中容器，限制为230dp正方形，避免轮盘过宽导致下方说明与转盘相互挤压。模拟器截图06c显示玩法转盘居中、说明位于轮盘下方，无重叠。
- 最终回归Run 49459066474（HEAD 77aa154bd1c8541de92cb22a027a17ab9be20997）全步骤成功：独立.review APK构建、包名与v2签名校验、Android 35 / Pixel 6模拟器启动、管理/陪玩切换、商城导航、列表滚动、HOME恢复、横屏、结算转盘动画完成、玩法转盘显示、费用键盘弹出/输入1234/收起、字体1.3倍。CI日志明确输出PASS。
- APK：Artifact 16842133868；包名 top.jianpushibie.wishplanet.review；versionCode 16；versionName 0.16.0-dev-review；APK大小9,067,895 bytes；SHA-256 91933bd62ddc195a5ec006ca70a587aea01ed6434e1910ff860f55270e6fea47；V2签名验证通过；Artifact ZIP有效期至2027-03-15。该包仍为Debug签名的离线只读预览，不是正式发布包。
- 模拟器截图复核：06b-wheel-animation-complete.png显示结果“积分 +3”正对固定指针、文字正向可读；06c-choice-wheel.png显示230dp居中布局与下方说明无重叠。此前中间Run 49458266605的录屏Artifact 16840892853已抽帧确认动画中轮盘确实旋转且文字正向；该Run仅因测试脚本误用Element.write保存XML而失败，应用动画本身正常。最终Run 49459066474已修正为ET.ElementTree.write并全绿；其新录屏文件捕获时机落在弹窗打开前，不把该MP4当作动画证明，动画终态截图与“本地转盘预览完成”断言作为最终Run证据。
- 性能边界：最终CI SwiftShader wheel-animation采样51帧、51 janky、P50 200ms、P90 500ms、P99 700ms；本轮还叠加屏幕录制，且为headless软件渲染，不能据此推断vivo真机帧率，也不能宣称60fps通过。此前无屏幕录制采样同样显示较高jank。必须保留真机实测。
- 阶段07保持92%、项目累计88.72%；阶段07.6仍需真实设备视觉/帧率/滚动/IME/横竖屏/字体/后台恢复验收。未合并main、未部署、未修改生产数据库、未发布正式APK。

## 2026-12-15｜阶段07 Run #37/#38 ANR恢复与转盘专项复测
- 当前分支HEAD：`d0844567fcae06079c5ccc70547fdb2cb127dae0`（`test: stabilize app launch after repeated Pixel Launcher ANR`）。Run #37 `49466185790`失败于模拟器交互阶段，日志显示ADB短暂连接失败，随后首屏控件“切换陪玩端”未被识别；APK构建、.review包名与v2签名检查均成功。该失败不构成应用崩溃证据。
- 修复提交 `d0844567fcae06079c5ccc70547fdb2cb127dae0`：首页控件连续3次检测后才确认启动；ANR恢复动作顺序调整；通过`am start -n`重新启动目标Activity；角色切换改用包含文本匹配。
- Run #38 `49466942671`成功，HEAD即上述提交。所有步骤通过：当前commit构建独立离线.review APK、包名与v2签名校验、Android 35 Pixel 6模拟器启动/交互、转盘录屏与未录屏动画、玩法转盘、横竖屏、费用IME输入1234/收起、字体1.3倍、后台恢复；Perfetto trace已捕获并完成基础SQL分析。
- APK Artifact `16845590925`，SHA-256 `fe0ce2c6709eebdd416c347250a41492285a53f63895e69ae12f0c6974c02ddb`（ZIP内`review-apk-sha256.txt`）；Evidence Artifact `16844274544`。两者均保留至2027-03-15。包名仍为`top.jianpushibie.wishplanet.review`，versionName `0.16.0-dev-review`，本地示例数据、无API请求、业务写入拦截；仅供内部视觉验收，不是正式发布APK。
- Evidence复核：管理/陪玩首页、商城、滚动、横屏、结算转盘结果、玩法转盘、键盘打开/输入1234/收起、字体1.3倍截图均存在。转盘录屏文件已在Artifact中。模拟器通过不能替代vivo PD2551/Android16真机验收。
- 最新CI headless SwiftShader gfxinfo：角色切换14/14 janky；商城导航13/13；商城滚动52/55；未录屏转盘39/40；键盘交互235/250。Perfetto Top app slices出现约319ms的`Choreographer#doFrame`/`traversal`峰值。该环境为软件渲染并受自动化/录屏/系统调度影响，不能等同真机帧率；但也不能宣称60fps通过。需在真实vivo设备分段复测，必要时再按真实设备trace定位。
- 阶段07仍92%，项目累计88.72%；阶段07.6真机视觉、真实帧率/掉帧、长列表滚动、IME、横竖屏、字体、后台恢复仍待用户设备验收。无main合并、无生产部署、无生产数据库修改、无正式release APK。
- 下一步：将此独立.review APK安装到vivo PD2551，仅做页面浏览、角色/Tab切换、滚动、转盘本地预览、键盘与方向/字体检查；不执行任何真实业务提交。收集真实设备截图与帧率后，才决定是否做针对性UI/绘制优化。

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

## Codex 接管核验
工作分支在接管时指向 `267c87681861c1ad1939fbde56214c87e644084e`，干净检出。远程 main 为 `8cbf7531d0b50562a30dda7d89996c1424dbd6ff`。与 Run #41 的 `f3fd64dd` 相比，只有三份文档有差异。Run #41 的作业成功，审核 APK 下载后复算 SHA-256 与记录一致。云端 ADB 设备列表为空。先在既有界面上采集结算页展开、折叠、题目及恢复状态，再对照同一套检查复测。
