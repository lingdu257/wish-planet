# 工作日志

## 2026-12-15｜从在线双角色系统切换为纯离线单机应用

用户明确要求取消老板/陪玩双机制，删除聊天与服务器依赖，只保留本地积分和随机转盘。

首个离线原型实施范围：
- 新建work/offline-standalone-20261215分支，基于旧分支c6523f1a，旧在线分支不动。
- 新包名top.jianpushibie.wishplanet.offline，版本1.0.0。
- 初版使用SharedPreferences持久化单一积分和转盘JSON状态。
- 默认积分转盘+1至+10，权重30/24/18/12/8/6/4/3/2/1，无空奖。
- 新建普通随机选择转盘、自定义转盘编辑、积分手动增减、本地流水和JSON备份。
- 移除角色、账户、聊天、消息、费用、订单、挑战、远程指定等在线服务页面和网络依赖。
- 移除INTERNET权限与在线API客户端。

后续用户明确纠正：取消双角色并不代表删除已设计的其他玩法。已补回完整玩法恢复计划，旧在线分支保留，后续按R1–R9迁移到离线版。

## 2026-12-15｜离线版首个APK构建与模拟器验收

- 离线改造提交：7d18691673eb3a9897bdfe106ed6382e4271c85e
- Kotlin单元测试和编译：Run 49484998511通过。
- Android 36模拟器：Run 49484998477通过；实际抽中+6积分，强制停止重启后余额仍为6，流水记录存在，备份入口可见。
- APK构建：Run 49484998412第2次尝试成功；首次因Maven Central HTTP 429限流失败，重试后Gradle BUILD SUCCESSFUL。
- APK包名top.jianpushibie.wishplanet.offline，versionName 1.0.0，8,805,663 bytes。
- APK SHA-256：f6fb0263933ad688ff780b8274de05a87d089d3fba391896035153cec783d551。
- GitHub APK Artifact：16852888026；v2签名验证成功；合并Manifest未请求INTERNET权限。
- 当前仅完成模拟器验收；vivo PD2551 / Android 16真机视觉、备份往返及长期稳定性仍待完成。

## 2026-12-15｜用户纠正完整玩法范围

- 明确保留V7/RC13完整玩法：战绩、每局幸运转盘、真心话、每日免费宝箱、自选心愿奖池、33件奖励、23张基础道具、8张稀有道具、6级契约、40种挑战、虚拟藏宝阁、荣誉、心愿、成就、图鉴、心愿树/屋/纪念册。
- 明确删除的是双角色、账号、聊天、服务器和陪玩费/本金/退款等在线收费机制。
- 新增docs/OFFLINE_FEATURE_RECOVERY_PLAN.md，定义R1–R9离线恢复路线。

## 2026-12-15｜R1 SQLite本地数据库首轮实现

- 以旧阶段02为规则参照：离线仅保留battle和reward两账户；旧promo映射reward，heart和budget不迁移。
- 新增SQLiteOpenHelper关系数据库：wallet_accounts、point_ledger、legacy_history、wheel_definitions、wheel_options、app_metadata。
- point_ledger使用SQLite触发器禁止更新/删除，所有钱包变动和流水同事务提交。
- 旧SharedPreferences余额完整迁入reward，写入期初流水；旧历史独立归档，不重复计入余额。
- 新版流水不再限制500条；v2备份完整保存钱包、流水、旧历史和转盘；兼容导入旧v1备份。
- 首页显示战绩/奖励账户，手动调整可选择账户；幸运积分转盘继续只记奖励积分。
- 新增13项Robolectric测试，连同原有5项转盘测试共18项。
- 修复转盘删除后再新增的排序冲突；增加同一账本并发写入和损坏旧数据恢复测试。
- Kotlin编译Run 49493834988通过；单元测试及APK构建Run 49493834961通过。
- APK包名top.jianpushibie.wishplanet.offline；SHA-256 815ba3aba0cd5195e544628d2717d0ba59d2c0dea53f73c5893676a45c08ed18；Artifact 16856488592。
- APK v2签名成功，最终Manifest未请求INTERNET权限。
- 最终修订后的Android 36模拟器回归Run 49493834972仍在执行；前一版模拟器Run 49492681934成功，抽中+2并在强制停止重启后保持2，历史及备份入口正常。
- R1最终验收等待最新模拟器回归完成；未生成正式release APK、不改main、不部署。
