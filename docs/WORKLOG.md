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


## 2026-12-14｜阶段03抽奖与统一转盘持续执行

### 规则来源重新读取
通过Library重新打开两份V7 PDF原文页面：
- 《心愿乐园_V7_完整玩法图解_双方讨论版.pdf》第03页：每5局2–3次真心话；积分奖整轮概率分布；日30/周150；超额保留。
- 同文件第04页：每7次提问权admin 5/player 2；50题主题概率；双方自愿、可换题/跳过/结束。
- 同文件第11–12页：每日宝箱33种、总命中率7.1614%、安慰分和7连未中保底；自选1–8件、每周2次、需持有20战绩分、抽取免费、中奖后自愿20分兑奖；所选概率不归一化。
- 《心愿乐园_V7_转盘玩法手册.pdf》第03/04/11/12/22页：每局一次、第二轮选题、三套抽奖并存、33种奖励和统一转盘操作/管理员指定/连续形变动画。
- 文档记录：`docs/PHASE_03_DRAW_WHEEL.md`。

### 代码审计结论
- `backend/spin.py`持久化5局分组和7次提问角色队列；积分奖励以1–10分条件权重分布，并受每日30/每周150实际发放上限；超额保留。
- `backend/app.py`实现每日一次宝箱、33件概率、未中安慰分、连续7次未中保底棒棒糖；自选1–8件、每周2次、持有20战绩分，抽取不扣分、中奖确认扣20分、放弃免费；概率保留未中区间。
- `backend/wheel_choices.py`实现gift/contract/card/vault/challenge的随机/指定推荐分离，推荐本身不扣积分、不生成订单。
- 发现第二轮真心话选题接口固定只允许player操作，不符合“获得提问权的一方决定问题”；已改为按`match_spins.asker`授权。
- 发现每日/自选抽奖动画仅显示“奖励/未中”两扇区；已改为免费宝箱33件目录+未中、自选实际所选项目+未中，并以服务端奖品ID映射结果位置。

### 源码修改
- `backend/spin.py`：第二轮选题/换题仅本轮asker可操作；非提问方403；双方仍可结束互动。提交`d2c8bbc1dce609bfbaac7f11457b3527f8b00263`。
- `SettlementSpin.kt`：第二轮按钮按admin/player真实提问权显示。提交`b07130e286ec41316ff86a002d78dcd55d88ecfd`。
- `WheelMotion.kt`：33件免费奖品、自选1–8件、未中扇区与服务器结果映射。提交`4467c100aa4fecfb697f58d7a64e1bf74a290f8f`。
- `tests/test_rc16_wheels.py`：增加asker角色权限回归；提交`91af7daa953433a38a0043016aede97cd09347e1`。
- `tests/test_rc13_rewards.py`：增加7连未中跨重启保底、自选概率未归一化、免费抽取不扣分、周次数和20分兑奖测试；提交`1550c2ddf77e8c363cb7cf2c2aa8ae056e501bdf`与`e841f0b2510d94566853028b863c2af88d47762a`。
- `backend-check.yml`和`android-compile-check.yml`增加阶段03分支触发器。

### CI首次失败与修正
- 后端首轮Run `49327071636`：98 passed、3 failed。
- 失败原因：旧测试假设player永远是提问人，与新规则按随机asker授权冲突；另有一个测试错误地从public wallet读取管理员内部misses字段。
- 未回退新规则；修正测试为根据本轮asker角色操作，并通过admin wallet核对内部misses。
- 首轮后端Run `49327548152`：101 passed、0 failed，8.17秒。
- 随后新增V7 33件奖品价格/概率逐项快照测试，最终Run `49328807761`：**102 passed、0 failed**，13.54秒。
- Android Kotlin compile-only Run `49327085094`：**BUILD SUCCESSFUL**，Gradle 8.9/JDK 17，14项任务成功；未运行APK assembly，未生成APK。

### 当前阶段进度
- 03.1 V7规则复核：100%。
- 03.2 后端状态机/概率/额度审计：100%。
- 03.3 真心话角色授权与状态边界：100%（102项测试、Kotlin编译通过）。
- 03.4 宝箱/自选奖池/保底/周额度测试：100%（102项测试通过）。
- 03.5 安卓转盘扇区和角色入口：100%（Kotlin编译通过；真机视觉验收留到阶段07）。
- 03.6 最终复审、文档、CI和交接：0%。
- 阶段03加权完成度90%；项目总进度30.8%。

### 未执行
- 未生成APK。
- 未部署或修改阿里云。
- 未操作生产数据库。
- 未合并main。
- 未进行真机视觉/帧率验收（阶段07）。

### 下一步
完成阶段03最后10%的独立复审：检查所有概率/额度/状态路径和客户端扇区映射；核对README/规则版本与决策台账；更新最终检查点。阶段03通过后进入阶段04（23张基础卡、8张稀有卡、免费掉落、40种挑战、6级契约）。


## 2026-12-15｜阶段03收尾
用户明确不增加独立确认页面；保持现有随机分配、双方自由结束、不保存回答和零扣分。最终CI 102 passed（49328807761），Kotlin compile-only成功（49327085094）。阶段03关闭，累计32%；开始阶段04，不生成APK。


## 2026-12-15｜阶段04首批开发
从阶段03最终提交 a67269b7cfba4a07c27f981c4842dd6d90e1e3c0 创建独立分支。新增连胜守护与藏宝阁折扣实际效果、无收益返还、恢复页装备入口；恢复23+8卡目录及游戏内观察员，修正幸运宝箱卡免费定位。最终后端109 passed（49406826067），Kotlin compile-only成功（49406848797）。阶段04 35%，累计37.6%。余下6张基础卡、稀有卡实际效果与获取、掉落与契约挑战专项回归仍待完成。详见 PHASE_04_GAMEPLAY.md。无APK、部署及生产库变更。


## 2026-12-15｜阶段04第二批执行
基线检查点4c002a200290be44f8724b1edac89694d3ff0d25；完成商城优惠卡、幸运宝箱卡、SSR收藏实际功能及安卓入口。保留历史原价预算、精确本金确认、取消返还、原等级映射；宝箱掉落及任务目标分档是新增实现决策，已记录。后端最终114项全部通过（49409640143）；Kotlin compile-only成功（49409597362）。阶段04约46.7%，项目累计39.47%。下一轮5/6/7/8四张基础卡、稀有卡效果与掉落、挑战契约全链路；不生成APK，不部署，不修改生产数据库。


## 2026-12-15｜阶段04第三批执行
从检查点75cd940adccdc09e0755edcd19b1065b43d34d2e恢复。完成重生、特赦、改命、偷天换日四张基础卡后端及安卓入口；新增独立奖励任务和一次改命记录，旧幂等指纹兼容。明确机会卡生效即消耗、普通退出免费、取消计划保留任务、失败无额外扣分；新增等级映射和任务参数留痕。改命支持幸运宝箱。最终后端120 passed（49411948791），Kotlin编译成功（49411888349）。阶段04 60%，累计41.6%。下一轮优先8张稀有卡实际效果与免费获取，然后40挑战、6契约和掉落全链路复核。无APK、部署或生产库操作。


## 2026-12-15｜阶段04第四批执行
从仓库最新60%阶段检查点恢复；23张基础道具已通过120项测试。本轮实现8张稀有卡的免费里程碑、库存、消费/返还、双契约、商城折扣、女王任务、真心话反转、梦幻宝箱及对应安卓入口；梦幻宝箱回执驱动统一转盘，不重复抽取。新增里程碑等参数明确记录为实施决定。最终后端128 passed（49418499346），最新安卓Kotlin源码编译成功（Run 49418489877）。中间编译错误已修复。阶段04 75%，累计44.0%。下一轮专项复核40挑战/6契约/掉落及最终审计。无APK、生产部署或main合并。


## 2026-12-15｜阶段04第五批V7完整玩法复核
逐项重开V7两份PDF第14–19页；复核40挑战、6级契约、稀有里程碑、每周基础掉落。新增测试验证所有挑战与转盘列表一致、任务越界、免费拒绝/退出、六契约边界、双契约共享上限、8张稀有卡真实里程碑。发现15淘汰事件漏发10淘汰里程碑，修复为两个独立事件。最新CI 141 passed、0 failed（49419712439）。阶段04.6完成，阶段04总计90%，项目累计46.4%。余下04.7最终独立审计。未编译APK、未部署、未修改生产数据库。



## 2026-12-15｜阶段04第六批独立审计
复核game.py、spin.py、wheel_choices.py核心状态流；新增背包12张、同种3张、预留卡仍占库存测试。首次CI暴露测试未考虑首局/10/15/3连胜/20淘汰免费掉落造成的5张占位，修正测试后最新CI 142 passed、0 failed（Run 49420367949）。阶段04约96%，项目累计47.36%。04.7最终整库复核及交接尚未完成；APK与生产部署继续暂停。



## 2026-12-15｜阶段04最终关闭
完成后端全量审计与Android UI接口复核。发现挑战转盘提示误称“已同步”，实际仅生成推荐，修正文案明确双方仍需自愿确认。后端142 passed（49420367949）；Kotlin编译BUILD SUCCESSFUL in 26s（49420670665）。阶段04正式100%完成，项目累计48.0%。阶段05转入心愿树/心愿屋/纪念册新增成长系统，按待设计扩展执行，不冒充历史V7功能。APK阶段08再编译；未部署、未合并main、未改生产数据库。



## 2026-12-15｜阶段05启动与首批完成
从阶段04最终检查点823f0833b515df2389b2db9ff9ab139433507c47建立分支work/phase-05-growth-20261215。重新读取V7两份PDF第20–21页，核对progress.py与安卓首页。确认10级永久荣誉、21项成就、33件图鉴和三个心愿已存在，不重复实现。发现心愿徽章只在读取/修改心愿时写入，余额短暂跨阈值后消费可能漏记；新增wish_goals、SQLite钱包余额上升触发器及启动迁移。新增测试143 passed（49421591079）；Kotlin编译BUILD SUCCESSFUL（49421549347）。心愿树/心愿屋/纪念册规则首稿已写入PHASE_05_GROWTH.md，明确为新增扩展，不是V7历史功能。阶段05 55%，项目累计55.7%。



## 2026-12-15｜阶段05第二批成长时间线与安卓首版
新增backend/growth.py和growth_events只读分页接口；SQLite触发器在业务事务内写入对局、荣誉、成就、心愿、奖品、道具、契约、挑战、藏宝阁和真心话完成事件；事件唯一来源去重且禁止更新/删除。对局纪念仅存淘汰、排名和入账，不存完整明细、私聊、真心话答案或媒体。新增6项growth测试，后端全量149 passed（49422732484）。新增GrowthPanel.kt三个页签：心愿树、心愿屋、纪念册；MainActivity读取growth事件。首轮Kotlin编译失败原因是注释字符串换行错误，已修复，最终BUILD SUCCESSFUL in 25s（49423693817）。阶段05 85.5%，项目累计59.97%。未生成APK、未部署、未改生产库。



## 2026-12-15｜阶段05最终验收与关闭
完成纪念册事件触发矩阵（对局、荣誉、成就、心愿、抽奖中奖/兑现/放弃、卡片、稀有卡、契约、挑战、奖励任务、藏宝阁、真心话完成/反转同意）；事件写入与来源业务事务同库提交，唯一来源去重、禁止修改/删除，分页只读。新增合同/挑战/藏宝阁事件测试，修正测试计划ID后全量150 passed（49424302602）。安卓心愿树/心愿屋/纪念册GrowthPanel及入口Kotlin编译成功（49423693817）。阶段05完成100%，项目累计62.0%。真机视觉验收留阶段07；APK阶段08再生成，未部署、未操作生产库。



## 2026-12-15｜阶段06最终验收与关闭
新增admin_audit：所有统一once事务的管理员成功写操作在同一事务写入，账户首次关联单独留痕；审计表append-only、管理员只读分页、no-store；普通玩家不可查看手机号目录或操作审计。修复分页游标由UUID误用为整数的问题，补充Response导入与测试pytest导入。最新后端153 passed（49425406766）；管理员审计UI Kotlin编译成功（49425041772）。确认五类指定玩法和独立真心话题目预设均可管理员指定/清除，玩家仍自愿确认。阶段06 100%，项目累计76.0%。下一阶段07真机视觉/性能/交互验收；APK阶段08再编译。


## 2026-12-15｜阶段06补充安全修复、管理中心整合与最终复验
在阶段06首轮验收后继续独立复核：
- 审计日志增加敏感字段最小化：过滤手机号字段、支付引用、设备凭据、令牌、密码、真心话具体题目和对局明细；账户目标手机号在审计记录中掩码。新增测试验证题目和外部支付引用不进入审计记录。
- 管理中心整合：下一次五类玩法指定和真心话题目指定集中到“管理中心”；原“玩法转盘”和“结算转盘”中的管理员设置入口改为提示，避免两处重复修改。玩家端随机推荐/接受指定流程保持不变。
- 发现库存型预设（背包道具/藏宝阁）失效时接口只返回preset=null，管理员无法区分“没有设置”和“已失效”。后端新增preset_invalid状态；管理中心显示失效提醒并提供清除恢复随机操作。玩家端指定失效仍返回409，不会使用失效道具。
- 新增审计测试：拒绝的管理员写操作不留成功日志、账户激活重试安全、支付引用脱敏；新增失效背包预设端到端测试。
- 后端最终CI：156 passed、0 failed、1 warning（Run 49435567573，26.45秒）。
- Android管理中心、审计摘要展示、玩法/真心话控制集中、失效预设清理Kotlin编译：BUILD SUCCESSFUL in 23s（Run 49435541472）。只编译Kotlin源码，不生成APK。
- 修正路线图阶段权重计算：阶段06权重为12%（不是14%）；阶段01–06完成后项目总进度为74.0%。
- 阶段06最终100%关闭。当前阶段分支头在文档更新前为5a8b40f2c223a40da3e552290711aa4d447e5efb；最新文档更新后分支继续前进。阶段07开始前不生成APK、不部署、不操作生产数据库、不合并main。


## 2026-12-15｜阶段07首轮UI性能审计与修复
从阶段06检查点ceeeb9356abef8410fec531c580bbc948e3cf238建立干净分支work/phase-07-ui-qa-20261215-r2。发现仓库另有旧phase07分支与阶段06分叉，未复用，避免混入过时实现。
- MainActivity主导航增加无淡入淡出的双向spring位移过渡；各页使用独立LazyColumn，切页重置滚动；主要动态列表增加稳定key。
- 根布局统一imePadding，Manifest加入adjustResize。
- MatchEditor额外奖励区域增加spring展开/收起。
- WheelGraphic复用remember Paint，减少每帧对象分配。
- ReadApi快照改为最多6路并发读取，避免19个请求完全串行；sendAction将403/404/405/410作为明确拒绝，避免权限/路由错误无限保留待重试。
- GrowthPanel纪念册改为高度受限的LazyColumn，避免一次性组合100条记录。
- 首轮CI暴露expand/shrink动画规格错误（Int与IntSize），修复两次后最新Kotlin编译BUILD SUCCESSFUL in 21s（49437956073）。后端回归156 passed（49437227726）。
- 阶段07当前90%；项目累计88.4%。未生成APK、未部署、未修改生产库；真实手机帧率/键盘/横竖屏/后台恢复验收仍待做。

## 2026-12-15｜主分支误写即时回滚记录
一次阶段文档更新未显式指定分支，误将PHASE_06_ADMIN.md作为新文件提交到默认main（提交84529c356d8d0f124c6337433e6a15840d9fe382）。发现后立即在main删除该文件并提交回滚（8cbf7531d0b50562a30dda7d89996c1424dbd6ff）。对比main回滚后提交与原基线dedc44a3c7eaff9fa603b55c645b2ff8fc73a630，GitHub返回files=[]，即文件树无差异；阶段06功能代码从未合并到main。main历史保留一次新增与一次删除的两条记录。后续所有写操作均显式指定工作分支。


## 2026-12-15｜阶段07内部审核APK构建
为阶段07真机UI验收增加一次性内部review构建，不作为正式发布：
- Android development build Run 49438365663：后端合约测试通过、Gradle assembleDebug成功、apksigner v2验证成功、artifact上传成功。
- Artifact名称wish-planet-phase07-internal-review-apk，ID 16833300283，约8.6MB ZIP，2027-03-15到期。
- APK SHA-256：6e35e0751d1dd89bab091e7700fce33039f2651035b9649a50cf77cd6ffc948c。
- 使用Debug签名，非正式签名包。应用API仍连接现有服务，真机验收仅浏览、切页、滚动、键盘和动画；不得确认任何会写生产账本的交易、结算或账户关联。
- 阶段07 92%，项目累计88.72%；剩余真机截图、帧率、横竖屏、字体缩放和后台恢复验收。


## 2026-12-15｜审核APK隔离为离线只读预览
复核发现第一版review APK仍连接现有API，且使用原包名；为避免安装冲突和误写真实账本，未将第一版交给用户使用，并实施安全替代：
- Debug构建applicationIdSuffix=.review，应用名“心愿乐园·只读预览”，与正式包独立并存。
- 预览模式加载本地demoSnapshot示例数据，不读取AccountVault、不登录、不调用ReadApi、不创建ActionStore、不发送网络请求。
- 所有业务操作在propose/execute层拦截；本地导航、列表滚动、菜单选择和输入框可操作；可切换管理端/陪玩端预览。
- Kotlin源码编译成功（Run 49439896011）；离线只读预览APK构建成功36s，v2签名验证通过（Run 49439896109）。
- Artifact ID 16832523646，ZIP约8.65MB，SHA-256：e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317。已下载并校验ZIP内APK的SHA与CI日志一致。
- 第一版连接API的Artifact 16833300283标记作废，不再提供链接。正式版不受.debug review suffix影响，release applicationId保持原值。
- 阶段07仍92%，真机截图/帧率/键盘/横竖屏/后台恢复尚待验收。


## 2026-12-15｜阶段07续接：审核包交付与模拟器验收
重新读取r2检查点，保留阶段07 92%、项目88.72%；没有重复执行阶段06或修改生产业务代码。下载Artifact 16832523646，提取APK 9,051,511 bytes，SHA-256 e20ac6281c5188d90f96644213be8137fe5f9af634605361db4b6aa251412317，与构建记录一致。上传既有Drive发布目录，文件名明确标记离线只读审核、非正式发布，文件ID 1mGGc-TpsNut2kEk8eNgWtTCdtBKUI8vj，目录回读大小一致。新增 scripts/review_device_smoke.py 和 .github/workflows/review-emulator.yml，使用API35模拟器对固定审核APK执行启动、角色切换、商城滚动、后台恢复、横屏、字体放大并保存合成示例截图/帧时间。首轮Run 49441465807在APK路径校验前失败：下载工具额外嵌套Artifact名称目录，并非APK启动错误。已设置merge-multiple:true（提交cc8f77936cb746071e0ee297618c10e86b02b023）；第二轮Run 49441617493已触发，尚未取得最终通过证据。真机帧率、IME、实际视觉和双端生产联调仍未验收。没有生成新APK、没有部署、没有修改main。


## 2026-12-15｜阶段07模拟器验收、截图复核与键盘专项扩展

- 下载并检查Android 35模拟器证据Artifact 16833831404：7张PNG、7份UIAutomator XML和gfxinfo报告。
- Run 49441617493已通过：只读预览APK哈希校验、安装启动、管理/陪玩切换、商城导航、5次滚动、HOME后台恢复、横屏、字体1.3倍。没有访问生产API或写入账本。
- 视觉复核确认横竖屏均能显示预览主界面；这些是CI模拟器截图，不是用户真机截图。
- gfxinfo聚合统计101帧、89帧janky（88.12%）、P50 65ms、P90 150ms、P99 650ms。采样横跨多个UI动作、截图和SwiftShader软件渲染，不能作为真机60fps判定；因此不宣称性能验收通过。
- 为避免把不同操作混为一个性能样本，扩展 `scripts/review_device_smoke.py`：分段采集角色切换、商城导航、滚动、键盘交互的gfxinfo；新增横屏费用页输入框的键盘弹出、输入和收起检查。提交 `6f5a8ae00347aeb45f60addd4af54a17e486bf5f`。
- 新CI Run `49444427585` 在本记录时仍在执行模拟器交互，等待结果后必须按日志修复，不提前记通过。
- APK未重新构建；不部署、不修改生产数据库、不合并main。阶段07暂保持92%，项目累计88.72%。


## 2026-12-15｜费用页键盘冒烟测试失败与诊断修正
- Run 49444427585失败于脚本断言 `Fee page did not open in landscape`；APK下载、哈希校验、安装、启动和之前的角色切换、商城导航、滚动、后台恢复、横屏均已完成。
- 失败Artifact 16834243262已下载检查；06-landscape.png显示应用仍在首页。日志没有AndroidRuntime FATAL EXCEPTION/ANR证据。不能据此断定是APK崩溃，也不能擅自修改业务UI。
- 目前尚未确认费用页未显示的原因：可能是点击/横屏坐标定位、页面切换时序、列表滚动位置或语义节点文本匹配。下一次运行必须保留点击后截图与XML来分辨。
- 提交 `18236b73f969b44abda000099f4caa06266029a1`：增加内容等待、回顶滚动、点击后截图/XML及失败时可见文本诊断。
- 新CI Run `49445415307`已排队；待运行完成后读取日志与Artifact再决定下一步。业务Kotlin源码未改，APK未重建，未部署、未修改生产库、未合并main。
- 阶段07仍92%，项目累计88.72%。


## 2026-12-15｜根因定位：横屏主体页面高度塌缩
- 复查第三轮CI Run 49445415307及Artifact 16834079547：费用Tab点击成功，XML中费用Tab selected=true；但横屏截图主体区域为空，首页横屏截图同样没有任何AnimatedContent主体节点。故不是点击事件未触发、也不是FeePage业务分支缺失。
- 根因：横屏时标题、预览提示、角色控制、TabRow及消息/结算两个独立快捷按钮占用过多纵向空间，导致AnimatedContent.weight(1f)主体高度塌缩。修复MainActivity.kt：横屏紧凑标题、合并版本副标题、隐藏冗余快捷入口（消息和转盘仍有导航Tab）、缩短间距。提交 `c10f55d199c3105531a168e7fff3636654af8944`。
- Kotlin compile-only Run 49446402437成功。
- 修改review-emulator workflow为从当前commit现场构建独立.review APK，验证包名和APK签名后运行模拟器；避免再对旧APK重复测试。workflow提交 `0776cdfc076524709092ea2e23fff8f506cefccf`。
- 测试脚本提交 `780100052c3dc38e56ff15df0b7669239669491a`，费用表单字段不可见时先在内容区滚动，再执行键盘测试。
- 新当前源码回归Run `49446518389`正在执行；旧固定APK重复Run `49446512473`不代表新代码结果。
- 不改生产后端、不合并main、不部署；阶段07仍92%。


## 2026-12-15｜横屏费用页恢复、输入框滚动定位修复
- Artifact 16836592041截图已复核：06-landscape.png显示横屏首页主体恢复；07-fee-after-tab.png显示费用Tab选中且FeeIntro主体正常显示。证明横屏布局高度修复生效。
- 当前Run 49446518389在费用页主体已显示后失败于输入框可见性断言，尚未触发键盘。XML显示FeeIntro所在LazyColumn滚动容器bounds为 `[170,613][2358,1017]`；之前固定滑动从y=1010开始，触点贴近底部系统手势区，07b截图内容未实际滚动。
- 新增 `swipe_largest_scrollable_up()`：解析UIAutomator树中scrollable=true节点，选择面积最大的页面内容容器，按其bounds计算起点/终点，最多尝试3次，每次保存截图；金额输入框出现后才点击。提交 `b15dcf30606afc56e8298598b20f3578b58f8fb6`。
- 竖屏标题保持旧布局（标题、副标题垂直排列），仅横屏采用紧凑横排；提交 `614e1f257e2a18c6d6ea7a4f08d2cfd80fb670a8`。Kotlin编译Run 49446929707成功，开发APK构建/签名Run 49446929677成功。
- 新脚本回归Run `49447371188`运行中；键盘测试仍待验证。没有修改服务端业务代码、生产数据库或main分支。


## 2026-12-15｜当前源码模拟器回归通过与IME遮挡修复
- Run 49447371188成功，Android 35 Pixel 6使用当前源码构建的.review APK完成：启动、角色切换、商城、滚动、后台恢复、横屏、费用页、输入框定位、键盘弹出、输入1234、键盘收起、字体放大。Artifact APK 16835729517，证据16836382900，SHA-256 `0e839e85d0c5bfd360641009ec250913602c01547c1da317bdc7c0cd9dbeb363`。
- 人工复核截图后发现键盘打开时输入框仍被顶部固定区域遮挡；键盘收起后输入值、金额和按钮均可见。旧脚本只断言键盘弹出成功，未断言字段在键盘上方可见，因此将IME状态判为未通过而非忽略。
- 分段gfxinfo记录：role-switch 20帧18 janky (90%)；shop-navigation 13帧13 janky (100%)；shop-scroll 67帧63 janky (94.03%)；keyboard-interaction 154帧138 janky (89.61%)，P50 81ms、P90 150ms、P99 250ms。headless SwiftShader数据不能代表真机60fps。
- MainActivity.kt提交 `f6082702a48337b6f83a640af69e71051cac8f7f`：键盘显示时收起冗余顶栏/通知/角色操作行/TabRow，显示紧凑应用标识和当前角色，为输入区让出空间。
- review_device_smoke.py提交 `53618f20cd9c334695d713dcd8b5bf9d921202eb`：增加IME打开时输入框仍可见、文本输入后数值可见、键盘收起后创建账单按钮可见的强断言。
- Run 49448246728（Kotlin编译）、49448246702（APK构建）、49448246754和49448274398（模拟器回归）运行中。
- 未修改后端、生产数据库或main；阶段07仍92%。


## 2026-12-15｜横屏回归脚本的旋转前置条件修复
- Run 49448246754与49448274398均失败于 `Missing visible control: 费用`。检查Artifact 16837206646后发现06-landscape截图实际仍是portrait 1080x2400，UIAutomator rotation=0，费用Tab在横向TabRow滚动区之外。故不是业务Tab或IME代码故障。
- 之前仅调用 `settings put system user_rotation 1` 在本轮CI没有实际旋转设备。脚本提交 `20a4045798d2b7dbb7b7ce00c30ce577256fc831`：同时调用 `wm user-rotation lock 1`，并读取UIAutomator根bounds确认width>height后才截图和点费用Tab；测试结束锁回portrait并验证方向。
- IME紧凑布局代码 `f6082702a48337b6f83a640af69e71051cac8f7f` 已通过Kotlin编译Run 49448246728；开发APK构建/签名Run 49448246702成功。由于前置横屏失败，IME期间字段可见性仍未验证。
- 下一轮只在确认实际landscape后才进入费用输入与IME断言。未改业务后端/生产数据/main。


## 2026-12-15｜修复方向断言的UIAutomator节点层级
- Run 49448947420失败于 `assert_orientation(True)`，错误为“Cannot read emulator display bounds”。检查UIAutomator XML结构：hierarchy根节点只有rotation属性，bounds位于其第一个子node；之前脚本从root直接取bounds，故方向断言自身出错，不能判断旋转失败。
- 提交 `28108d7830c07bf08ef9c060a162c5f60b56a4b5`，改为从第一个node取bounds，并将hierarchy rotation保留在错误诊断中。
- 下一轮重新验证wm user-rotation lock与实际屏幕宽高，再继续费用/IME测试。


## 2026-12-15｜IME输入框可见截图通过，修正收起后按钮可见断言
- Run 49449576433已执行到键盘收起后断言，Evidence Artifact 16836958684已下载、解压并检查。06-landscape.png尺寸2400x1080，XML rotation=1，证明模拟器实际进入横屏。
- 08-keyboard-open.png截图中紧凑顶栏仅显示应用名和管理端预览状态，输入框label与紫色边框位于数字键盘上方，无遮挡；08b-keyboard-typed.png显示1234已输入且EditText focused=true。IME期间UI缺陷在模拟器中已获得明确截图证据。
- 该Run的失败断言是键盘收起后“创建账单”按钮必须立即出现在当前视口。FeeIntro.kt把可用本金、说明、输入框、金额提示、Button及备注全部放入一个Panel，再作为LazyColumn单个item；之前只滚动到输入框可见，并没有滚动到Panel尾部，故按钮在当前viewport之外是合理可能。失败证据尚不足以判定应用逻辑故障。
- 新脚本 `58ec45211444dcef27039a24cde85e556edb1693`：Back后截图；确认IME确实隐藏；确认1234值仍保留；若按钮未显示，按真实scrollable节点bounds最多继续滑动3次，逐次截图，再确认“创建账单”可达。
- 新增IME状态regex最初在Python raw string多转义了一层，随后 `dacff803e5290c9d3f888dac4d704c1dbdab81a4`修正。新CI待运行。
- 没有改业务FeePage.kt或生产API；阶段07仍92%，60fps及真机验收仍未通过。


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


## 2026-12-15｜转盘专项修复与CI全绿
- WheelMotion.kt将转盘扇区旋转与文字层拆开，文字位置随角度变化、字形保持正向；指针固定。ChoiceWheel.kt和SettlementSpin.kt统一限制居中230dp方形轮盘。
- 自动化脚本增加屏幕录制，并修复XML写入错误，提交 77aa154bd1c8541de92cb22a027a17ab9be20997。
- Run 49459066474全绿：Android 35 Pixel 6模拟器通过启动、角色切换、商城、滚动、后台恢复、横屏、转盘动画/玩法轮盘、费用IME输入/收起、字体1.3倍；APK包名.review、v2签名通过。
- APK Artifact 16842133868，SHA-256 91933bd62ddc195a5ec006ca70a587aea01ed6434e1910ff860f55270e6fea47；证据Artifact 16842437292。人工复核06b/06c截图，转盘文字正向、结果指针定位正确、静态轮盘无说明重叠。
- SwiftShader wheel-animation gfxinfo 51帧全janky（P50 200ms/P90 500ms/P99 700ms），软件渲染与录屏影响很大，不代表真实设备；60fps仍未验收。阶段07仍92%、项目88.72%，未合并main、未部署、未修改生产数据库。



## 2026-12-15｜Run #37失败定位、ANR恢复修复与Run #38全绿
- Run #37 `49466185790`失败于模拟器交互步骤。日志出现ADB daemon短暂连接异常，随后测试未识别“切换陪玩端”；APK构建、包名与签名步骤已通过。没有证据表明应用崩溃。
- 修改`review_device_smoke.py`：首屏改为连续三次命中才视为稳定；Pixel Launcher ANR恢复顺序调整；重启使用`am start -n ACTIVITY`；角色切换使用`tap_contains`。提交`d0844567fcae06079c5ccc70547fdb2cb127dae0`。
- Run #38 `49466942671`全步骤成功：独立.review APK构建与签名、Android 35模拟器交互、结算转盘录屏/未录屏动画、玩法转盘、横竖屏、费用IME输入1234/收起、字体1.3倍、后台恢复、Perfetto trace分析、APK与证据上传。
- APK Artifact `16845590925`，SHA-256 `fe0ce2c6709eebdd416c347250a41492285a53f63895e69ae12f0c6974c02ddb`；Evidence Artifact `16844274544`。均为内部离线只读review证据，非正式release。
- 性能警报：SwiftShader gfxinfo分段janky率仍高（角色切换100%、商城导航100%、商城滚动94.55%、未录屏转盘97.5%、键盘94%）；Perfetto出现约319ms Choreographer/traversal峰值。此CI环境不代表vivo真机帧率，不可宣称60fps通过；需真机分段采样复核。
- 当前阶段07保持92%、项目累计88.72%；未合并main、未部署、未修改生产数据库。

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
