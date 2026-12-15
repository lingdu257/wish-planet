# 当前项目检查点｜心愿乐园
2026-12-15：阶段01–06全部完成；阶段07进行中92%；项目累计88.72%。
- 当前工作分支：work/phase-07-ui-qa-20261215-r2
- 阶段07基线：阶段06检查点 ceeeb9356abef8410fec531c580bbc948e3cf238。
- 阶段07最近主要代码提交：8ead88c01d15f3ee455245ffa44c4af2965c0189；之后仅追加隔离审核构建、CI与测试脚本/文档。
- Android Kotlin compile-only：BUILD SUCCESSFUL in 21s（Run 49437956073）；只编译源码，无正式APK。
- 后端回归：156 passed、1 warning（Run 49437227726）；阶段07未修改后端业务规则。
- 第一版审核APK（Artifact 16833300283）未隔离、连接现有API，已标记作废，禁止安装。最新安全只读预览APK：Run 49439896109，Artifact ID 16832523646；applicationId独立追加.review，应用名“心愿乐园·只读预览”，本地示例数据，不登录、不联网、不写入任何业务数据；Debug APK BUILD SUCCESSFUL in 36s，apksigner v2验证通过；SHA-256 `e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317`；ZIP约8.65MB，2027-03-15到期。
- 已完成：主导航无淡入淡出的双向spring位移；列表稳定key与切页滚动重置；全局IME避让和adjustResize；战绩额外区spring展开/收起；Wheel Paint复用；最多6路并发快照加载；HTTP 403/404/405/410明确拒绝；纪念册历史惰性列表。
- 已通过Android 35 Pixel 6模拟器只读预览冒烟测试（Run 49441617493）：APK哈希校验、安装启动、管理/陪玩角色切换、商城导航、5次滚动、HOME后台恢复、横屏、字体1.3倍均通过；证据Artifact 16833831404，包含7张模拟器截图、UI XML与gfxinfo。
- 性能限制：该次聚合gfxinfo统计101帧、89帧janky（88.12%）、P50 65ms、P90 150ms、P99 650ms。统计跨越页面操作、截图、滚动、旋转与字体缩放，并使用CI SwiftShader模拟器；不能据此判断真实手机帧率，但绝不能标记60fps通过。已追加按操作分段采样与费用输入法测试脚本。
- 最新脚本提交：6f5a8ae00347aeb45f60addd4af54a17e486bf5f；新CI Run 49444427585在本检查点更新时仍处于运行中，重点验收费用页键盘弹出、输入、收起及分段gfxinfo。
- 阶段07待完成：新一轮键盘CI结果；真机截图、实际帧率/掉帧、长列表滚动、IME遮挡、横竖屏、字体放大、后台恢复与账号切换验证。模拟器通过不能替代真机验收。
- 阶段07仍按92%记录；项目累计：01–06合计74%，07为16%×92%=14.72%，08为0%，总计88.72%。
- 审核APK是Debug签名，非正式发布包；预览包使用本地示例数据，完全不连接API，所有业务提交被拦截；可安全切换管理端/陪玩端、滚动、打开菜单和输入框。
- 不生成正式APK、不部署、不修改生产数据库、不合并main；阶段08再做正式安全审计、部署、release签名APK和回滚。
- 主分支误写文件已立即删除回滚：main新增PHASE_06_ADMIN.md的提交84529c356d8d0f124c6337433e6a15840d9fe382，随后删除提交8cbf7531d0b50562a30dda7d89996c1424dbd6ff；与原main基线比较files=[]，树内容恢复，阶段06功能代码未合并main。详见WORKLOG.md。
- 下一步：取得Run 49444427585结果；完成只读预览包真机视觉/性能验收；之后关闭阶段07，再进入阶段08。
- 恢复工作先读 PROJECT_ROADMAP.md、PHASE_07_UI_QA.md、WORKLOG.md、OPEN_DECISIONS.md。

## 2026-12-15｜阶段07续接：审核包交付与模拟器验收
重新读取r2检查点，保留阶段07 92%、项目88.72%；没有重复执行阶段06或修改生产业务代码。下载Artifact 16832523646，提取APK 9,051,511 bytes，SHA-256 e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317，与构建记录一致。上传既有Drive发布目录，文件名明确标记离线只读审核、非正式发布，文件ID 1mGGc-TpsNut2kEk8eNgWtTCdtBKUI8vj，目录回读大小一致。新增 scripts/review_device_smoke.py 和 .github/workflows/review-emulator.yml。首轮Run 49441465807在APK路径校验前失败：下载工具额外嵌套Artifact名称目录，并非APK启动错误。已设置merge-multiple:true（提交cc8f77936cb746071e0ee297618c10e86b02b023）；Run 49441617493完整通过Android 35 Pixel 6模拟器冒烟测试，生成Artifact 16833831404。截图和XML已检查。聚合gfxinfo显示高jank，但测量混合了截图/页面操作/旋转和SwiftShader环境，不能作为60fps验收。随后提交6f5a8ae扩展键盘与分段性能测试；Run 49444427585在本检查点更新时仍在运行。真机帧率、实际视觉和双端生产联调仍未验收。没有生成新APK、没有部署、没有修改main。
