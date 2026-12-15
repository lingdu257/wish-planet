# R1｜SQLite本地数据库与积分账本

日期：2026-12-15  
分支：work/offline-standalone-20261215  
状态：源码、18项单元测试、Kotlin编译及Debug APK构建通过；最终Android模拟器回归正在执行。

## 1. 目标与边界

R1将最小离线原型的SharedPreferences整包JSON状态迁移为SQLite关系数据库。它是后续R2–R8的本地数据基础。

- 单机、完全离线，不添加INTERNET权限。
- 不恢复老板/陪玩角色、登录、聊天、服务器、费用、本金或退款。
- 只保留战绩积分与奖励积分两类可用账户。
- 积分变动、账户余额和流水必须在同一SQLite事务中提交或回滚。
- 积分流水不再限制500条；旧版500条历史单独归档，不重复计入余额。
- 备份v2包含两类账户、完整流水、旧历史归档、转盘定义和选项；仍支持导入旧v1 JSON备份。

## 2. 原账本对照与离线转换

旧在线阶段02定义battle、promo、heart、budget四类内部字段。旧在线阶段02同时包含陪玩费转换、本金退款和管理员奖励预算，均属于已取消的双角色/服务器经济流程。

离线版只保留两个用途：
- battle：战绩积分，供后续对局结算、挑战等业务使用。
- reward：奖励积分，供免费抽奖、奖励和成就等业务使用。旧字段promo统一映射到该账户。

明确删除：
- heart：陪玩本人现金费用转换的心愿本金。
- budget：服务器管理员维护的现金奖励预算。
- 费用账单、退款冻结、外部支付参考编号和管理员资金操作。

本地奖励商城后续只记录积分兑换与本地兑现状态，不执行真实支付，不建立现金账户。

## 3. 数据迁移策略

### 3.1 SharedPreferences旧状态

旧版单一points余额没有记录每笔手动调整属于战绩还是奖励，因此不伪造分类来源。迁移时：
- 旧余额完整迁入reward账户，确保任何积分不丢失。
- 写入一笔legacy_opening_balance期初流水，作为新账本的唯一期初余额来源。
- 旧版history最多500条保留到legacy_history归档表，UI标记“旧版历史归档”，不再次参与新账本余额加总。
- 旧转盘和选项完整迁移，保留原顺序。
- SQLite事务内写入迁移完成标记，避免重启重复迁移。
- 若旧JSON损坏，原始内容保留到SharedPreferences的corrupt_state_backup，不静默覆盖为新数据。

### 3.2 旧版v1 JSON备份

导入v1备份时采用相同策略：points迁入reward，生成期初流水，旧history作为归档；不丢失旧转盘。

### 3.3 新版v2 JSON备份

备份包含：
- wallets：battle与reward余额。
- ledger：完整积分流水、事务ID、账户、余额快照和数据库序号。
- legacy_history：旧版归档。
- wheels：转盘定义、系统标记和原始排序。
- 每个wheel的全部选项、权重和积分变化。

导入前先校验积分流水逐账户累计值与钱包余额完全一致、ID/事务ID/序号唯一、余额不为负、转盘选项合法、转盘排序唯一。校验失败时不打开写入事务，不覆盖现有数据。导入成功时在一个SQLite事务内替换全部备份数据。

## 4. SQLite结构

| 表 | 用途 |
|---|---|
| wallet_accounts | battle/reward两个钱包余额 |
| point_ledger | 永久积分流水，含事务ID和每次变动后的账户余额 |
| legacy_history | 旧版历史归档，不参与新账本计算 |
| wheel_definitions | 转盘定义、系统标记、排序 |
| wheel_options | 转盘选项、权重、积分变化 |
| app_metadata | 数据迁移标记和本地元数据 |

### 流水保护

- 每笔流水有唯一entry_id。
- transaction_id + account_key唯一，支持未来一笔业务事务同时变动多个积分账户。
- SQLite触发器禁止正常业务更新或删除point_ledger行。
- 业务层余额更新和流水插入在同一事务内。
- 新流水永久保留，不再裁剪到500条。
- 备份恢复在事务内临时替换数据并重建保护触发器。

### 事务规则

- 战绩积分和奖励积分分别独立扣除，不允许账户余额为负。
- 两类积分合计不得超过Int上限。
- 当前幸运积分转盘仍只向奖励积分账户记账。
- 手动调整提供明确的战绩/奖励账户选择。
- 未来对局结算由R2向战绩积分账户写账。
- 未来奖励、抽奖和成就模块由各自业务事件写账，不允许直接改钱包余额。

## 5. 本轮源码改动

- OfflineStore.kt：以SQLiteOpenHelper取代SharedPreferences整包状态存储；新增双账户、永久流水、旧历史归档、转盘关系表、备份v2和v1迁移。
- OfflineWheelEngine.kt：新增账户类型、双钱包状态、账户化流水和转盘排序。
- OfflineWishPlanet.kt：首页显示积分总额及战绩/奖励拆分；手动调整选择账户；历史显示账户类型和旧版归档标记。
- build.gradle.kts：添加Robolectric测试环境，并将Robolectric Android SDK依赖下载指向CI备用Maven镜像。
- settings.gradle.kts：增加构建时Maven Central备用镜像；只影响CI依赖下载，不增加APK网络权限。
- OfflineStoreTest.kt：13项SQLite专项测试；加上原有5项转盘引擎测试，共18项单元测试。
- scripts/offline_smoke.py：更新自动化验收，匹配双账户积分卡片和带账户类型的历史记录。

## 6. R1测试范围

1. 新库初始双账户为零，默认转盘顺序不变。
2. 战绩与奖励积分分别入账，重开数据库后余额与流水保留。
3. 幸运积分转盘只改变奖励账户。
4. 连续写入520笔后，流水仍全部存在。
5. SharedPreferences旧状态迁移一次且不会重复导入。
6. v1 JSON备份仍可导入。
7. v2备份往返保留账户、流水和转盘顺序。
8. 伪造钱包余额但不匹配流水的备份被拒绝，原数据不变。
9. 积分不足的扣除事务回滚，不改变余额和流水。
10. SQLite触发器拒绝更新或删除积分流水。
11. 删除并新增自定义转盘后，排序编号仍唯一。
12. 并发调用同一账本时，80次积分调整无丢失，流水与余额一致。
13. 损坏旧版JSON时，原始数据保存在corrupt_state_backup，默认初始化不覆盖原文。

## 7. CI结果

- Kotlin生产源码编译：Run 49493834988，success。
- 单元测试与Debug APK：Run 49493834961，success；Gradle执行testDebugUnitTest及assembleDebug均成功。
- APK包名：top.jianpushibie.wishplanet.offline。
- APK SHA-256：815ba3aba0cd5195e544628d2717d0ba59d2c0dea53f73c5893676a45c08ed18。
- APK Artifact：16856488592。
- APK v2签名验证成功；合并Manifest未发现android.permission.INTERNET。
- 最终Android 36模拟器验收：Run 49493834972正在执行安装、抽取、强制停止、重启和数据恢复回归。
- 先前同一代码路径的模拟器Run 49492681934成功：实际抽中+2积分，强制停止重启后仍为2，积分记录和备份入口正常。最终修订后的代码仍需以最新Run为准。

## 8. 尚未宣称完成的事项

- 最新模拟器Run未完成前，不把R1标记为最终验收完成。
- 本轮不生成正式release APK，不要求用户安装、不改main。
- Robolectric与模拟器通过不等于vivo PD2551真机验收。
- R1通过后仍要在后续阶段继续复核本地数据库迁移、备份恢复和长时间运行。
- R1不代表R2战绩结算、R3抽奖、R4商城等已实现。

## 9. 依据

旧在线阶段02文档docs/PHASE_02_LEDGER_AUDIT.md及backend/progress.py用于核对旧钱包字段和荣誉/成就业务数据来源。离线转换严格剔除已取消的heart、budget和收费流程，不将旧在线服务端状态伪装成本地已发生记录。
