# 心愿乐园工作日志

本文件只追加，不覆盖旧记录。每条记录应能让新聊天窗口在不依赖聊天上下文的情况下恢复项目状态。

## 2026-12-14｜阶段01｜历史规则追溯与统一规则基线

### 本次目标
找回历史规则来源，对照RC16仓库真实实现，建立可持续维护的阶段计划、规则基线、冲突台账和当前检查点。不得编译APK或修改业务代码。

### 实际完成
1. 核实GitHub仓库：`lingdu257/wish-planet`。
2. 核实主分支：`main`；阶段基线提交：`dedc44a3c7eaff9fa603b55c645b2ff8fc73a630`。
3. 找回并逐页读取两份Library PDF：
   - `心愿乐园_V7_完整玩法图解_双方讨论版.pdf`（22页）
   - `心愿乐园_V7_转盘玩法手册.pdf`（22页）
4. 核对RC16 README、规则JSON、后端账本/费用/游戏/转盘/推荐/进度模块、安卓转盘/挑战界面及RC16转盘测试。
5. 发现并登记关键差异：藏宝阁SSR缺失、赎回数值未形成接口、藏宝阁折扣卡效果冲突、P1“游戏内观察员/摄影师”名称冲突、8张基础卡preview_only、8张稀有卡未配置、三账本与双余额显示差异、抽奖转盘视觉仅显示“奖励/未中”、规则版本元数据滞后等。
6. 将心愿树/心愿屋/纪念册与V7历史规则分开，标为后续新增扩展；未把“奖池扩容卡”误写为V7原始道具。
7. 建立独立文档工作分支：`work/phase-01-rules-baseline-20261214`。

### Git留痕
- `docs/PROJECT_ROADMAP.md`：提交 `bfd5f3ac4fcf7a693d8116aae8e411dd85bee9f8`
- `docs/PHASE_01_RULE_BASELINE.md`：提交 `401ee98ae1776aa16970999f917e8e6636b64fb5`
- `docs/OPEN_DECISIONS.md`：提交 `5899e81ea30d598431e522d91e106a633abbc3a3`

### 测试与构建
- 本次未运行pytest或GitHub Actions。
- 本次未修改业务源码或数据库。
- 本次未部署服务器。
- 本次未编译APK（符合用户要求）。

### 完成度
- 阶段01：90%（最后10%等待用户确认规则来源优先级及冲突处理原则）。
- 项目总进度：7.2%（阶段01权重8% × 90%）。
- 不得将文档完成度解释为功能开发完成度。

### 下一步
1. 等待用户确认阶段01规则基线优先级。
2. 用户确认后，将阶段01标记100%，冻结规则基线。
3. 进入阶段02前，重新读取`CURRENT_CHECKPOINT.md`、`OPEN_DECISIONS.md`及阶段01规则基线。
4. 阶段02优先审计三账本显示、费用转换、赠送释放、退款锁定、商城兑换和订单预算，不先做UI美化或APK构建。

### 新窗口恢复指令
读取以下文件后继续，不重复已完成工作：
- `docs/PROJECT_ROADMAP.md`
- `docs/PHASE_01_RULE_BASELINE.md`
- `docs/OPEN_DECISIONS.md`
- `docs/WORKLOG.md`
- `docs/CURRENT_CHECKPOINT.md`


### 补充留痕｜检查点文件提交
- `docs/CURRENT_CHECKPOINT.md` 已创建，提交：`23c17181d8c39a8f41bc2f1bdb46359809bdf5da`。
- 当前阶段分支最新提交为上述SHA。
- 本次工作仍未修改业务代码、运行测试、部署服务器或编译APK。


## 2026-12-14｜阶段01确认与阶段02首批执行

### 阶段01确认
用户在阶段01确认提示后回复“继续”。按上下文确认采用`PHASE_01_RULE_BASELINE.md`第2.3节来源优先级：
1. 用户最新明确要求最高优先。
2. V7双方讨论版恢复原始玩法意图。
3. V7转盘手册约束对外表达。
4. RC16代码用于确认实际实现，不用来删减历史规则。
5. 新功能单独标记，冲突先登记。
阶段01正式100%完成，规则基线冻结。个别玩法细节仍保留在OPEN_DECISIONS，进入对应阶段前再确认。

阶段01冻结记录：
- `docs/PHASE_01_RULE_BASELINE.md`：`e3ae0e5b4f87d8d206c9bf076f0684c2d1bc7cd2`
- `docs/OPEN_DECISIONS.md`来源优先级确认：`e057739f954dc955f10030377f3e83a79be3748b`
- `docs/PROJECT_ROADMAP.md`：`cf182d61e5cb2a52ac2ad2cb076b15a9bd2eeed6`

### 阶段02项目分支
从阶段01最新留痕提交`2e15e0bfcbb721b6c42d2462b53b645196ac77fa`创建独立分支：
`work/phase-02-ledger-audit-20261214`
不修改main，不覆盖阶段01分支。

### 本次源码审计
实际重新读取并核对：
- `backend/app.py`
- `backend/fees.py`
- `tests/test_fees.py`
- `tests/test_core.py`
- `android/.../FeePage.kt`
- `android/.../MainActivity.kt`
- `android/.../Actions.kt`
并检查游戏模块、进度模块和转盘模块的积分变动路径。

确认当前钱包内部字段为battle/promo/heart/budget；安卓首页把battle+promo合并显示为赏金积分，heart单独显示；商城兑换优先promo，再battle，最后才使用明确确认的heart。基础道具消费battle。

### 首批修改与提交
- `backend/app.py`：新增budget_ledger、旧库期初余额快照、管理员预算流水API；所有预算充值/预留/返还改为同事务留痕；生产模式所有商城兑换都要求精确价格及本金确认；exchange订单缺失原始账本时拒绝兑现。提交`1d3c29bc5ad39fe0ad4eb4162b3a7efbb03466db`。
- `FeePage.kt`：修正本金/赠送积分单位，避免与人民币“分”混淆。提交`17c8ed157f266db5111909a5ceda8efe58489efb`。
- `MainActivity.kt`：增加积分流水页；管理员额外显示预算流水。提交`182f3bb69af4e97a3bdd7600ccebbdda3853c21e`。
- `tests/test_economy_audit.py`：新增费用分档边界、选择变更、跨批次本金分配、预算流水对账、旧库迁移、缺失账本兑现拒绝、生产价格确认测试。初始提交`7278324dfdde353be481ca3a2d578adca25b9fad`，随后修正生产会话测试和promo余额断言，当前测试文件最新提交`f5c1e8d1419a24e56f880047d135e54f9e70958a`。
- `.github/workflows/backend-check.yml`：只对阶段02分支的backend/tests变更自动运行pytest，不构建APK。提交`2033d999d8151bc02e16d78a19bc75c4ccf40fed`。

### CI实际结果
- Run ID `49278355873`：96 passed、1 failed。新增测试错误预期promo=87，实际应为37（兑换已先消耗原有50分promo）。
- Run ID `49278630809`：仍因该测试的第二处promo断言未同步修正而失败；96 passed、1 failed。
- 已将两处断言都改为37；第三次Run ID `49279297510`在本条工作日志更新时为进行中，尚不能记为通过。
- GitHub Actions失败属于测试预期断言未同步，不应把它描述为后端代码已经通过。等待第三次结果；若仍失败，读取具体日志修复后再运行。

### 文档与进度
- `docs/PHASE_02_LEDGER_AUDIT.md`：`4ce1f31359ae9c17c61f5e3c288e130d3594426e`，后更新进度至66%，提交`9d971ca2c5c229b37b34f449c31edef10446a9d1`。
- `docs/PROJECT_ROADMAP.md`阶段进度计算更新至15.92%，提交`aece5975faf11cf84ae1d953979c3fd2fc519547`。
- `docs/OPEN_DECISIONS.md`追加E01–E06状态，提交`8f40ca472cc5cf8f15e99cf29a94acced193ceab`。
- 阶段02当前完成度按子任务权重计算66%；后端回归仍未通过，安卓尚未编译，故不能标记阶段02完成。

### 未执行
- 未部署或修改阿里云。
- 未修改生产数据库。
- 未编译Android APK（包括正式版）。
- 未执行真机验收。
- 未合并到main。

### 下一步
1. 检查CI Run ID `49279297510`最终结果并读取日志。
2. 如通过，追加全量测试通过记录；如失败，按日志修复并再次触发。
3. 复查budget_ledger合计与wallet.budget一致性，核对所有预算变动路径。
4. 完成安卓代码静态复查；不生成APK。
5. 阶段02最终复审、更新检查点和交接后再进入阶段03。


### 补充留痕｜阶段02自动化验证结果

#### 后端全量回归
- 第三次GitHub Actions Run ID：`49279297510`。
- 结果：**97 passed, 0 failed**，耗时11.04秒。
- 运行环境：GitHub Actions、Python 3.12、pytest 9.2、FastAPI 0.128.2。
- 仅出现Starlette/AnyIO弃用警告，不影响本次通过结果。
- 此结果覆盖当前分支截至测试提交`f5c1e8d1419a24e56f880047d135e54f9e70958a`的后端代码与测试。

#### 安卓Kotlin编译
- 新增compile-only工作流：`.github/workflows/android-compile-check.yml`。
- Run ID：`49279679652`，结果success。
- Gradle 8.9、JDK 17，执行` :app:compileDebugKotlin `，14项Gradle任务完成，BUILD SUCCESSFUL。
- 只编译Kotlin源码；没有执行`assembleDebug`，没有生成APK，没有上传APK制品。
- 这只证明当前Kotlin源码通过编译，不代表已安装真机或完成视觉/性能验收。

#### 阶段02进度
- 02.1 审计钱包/费用/退款/商城/订单：100%。
- 02.2 账本缺口和测试缺口登记：100%。
- 02.3 后端预算流水及交易完整性修复：100%（97项后端测试通过）。
- 02.4 安卓积分流水及费用单位修正：100%（Kotlin编译通过，真机验收留到阶段07）。
- 02.5 自动化边界测试和CI：100%。
- 02.6 最终独立复审、README/版本说明和交接：0%。
- 阶段02：95%；项目总进度：19.4%。

#### 当前限制
- 未部署或修改阿里云。
- 未操作生产数据库；旧库迁移仅由自动化测试覆盖。
- 未生成APK。
- 未真机验收。
- 未合并到main。

#### 下一步
完成阶段02最后5%的独立复审、文档版本核对和最终检查点。通过后建立阶段02交接，并开始阶段03抽奖及转盘系统专项。


### 补充留痕｜阶段02最终预算全路径回归与验收

#### 最终后端回归记录
- Run 4：`49280633205`，97 passed，覆盖首次预算流水和免费抽奖预留。
- Run 5：`49280869988`，96 passed、1 failed；新增“自选奖池接受后继续预留 + 每日抽奖”场景后，测试中的免费抽奖中间余额期望未更新。
- Run 6：`49281025482`，96 passed、1 failed；同一测试第一处余额断言被误改。
- Run 7：`49281706992`，96 passed、1 failed；同一测试第二处余额断言仍未同步。
- Run 8：`49281869736`，**97 passed、0 failed**，耗时11.83秒。最终断言按实际业务顺序修正：商城兑换取消恢复预算；自选中奖放弃返还；自选中奖接受则预算保持预留直到实际兑现；每日免费抽奖继续预留；最后预算流水合计等于wallet.budget。
- 上述失败均为新增测试断言中的期望余额未随测试场景扩展同步更新；最终Run 8已通过，业务源码没有因这些测试预期错误再做额外改动。

#### 全后端余额变动复核
对backend目录全部Python文件重新搜索`UPDATE wallet`、`INSERT INTO wallet`和`DELETE FROM wallet`：
- battle/promo/heart只通过`backend/app.py`中的`change()`统一更新并写入积分ledger。
- budget只通过`budget_change()`统一更新并写入budget_ledger。
- `misses`为免费抽奖连续未中奖计数，不是积分余额，独立更新。
- fees.py、game.py、progress.py、spin.py、accounts.py、messages.py、sessions.py、wheel_choices.py没有绕过上述余额更新入口的直接wallet余额写入。
- 预算流水对账测试覆盖：初始预算、管理员追加、商城预留/取消、每日免费抽奖预留、自选奖池预留后放弃、自选奖池预留后接受并兑现、旧数据库升级期初快照。
- 管理员预算流水权限测试通过；玩家无法读取管理员预算流水。

#### 阶段02最终状态
- 后端全量回归：97/97通过。
- Android Kotlin compileDebugKotlin：通过；无APK生成。
- README已补充阶段02说明。
- 阶段02审计报告、决策台账、路线图和工作日志均已更新。
- 阶段02：100%；项目总进度：20.0%。
- 未部署阿里云、未操作生产数据库、未生成APK、未真机验收、未合并main。

#### 下一阶段
开始阶段03：每局幸运转盘、每日免费宝箱、自选心愿奖池、真心话第二轮选题、统一玩法推荐转盘。先审计实际概率、状态机、动画结果映射和管理指定规则；不擅自改变已冻结的V7奖池权重和分组规则。
