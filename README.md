# 心愿乐园 Offline

普通单机离线Android APK。取消老板/陪玩双角色、账号、聊天和服务器连接，但保留此前完整设计的奖励、惩罚、积分、抽奖、真心话、道具、挑战和成长玩法。

## 当前真实状态

已完成R1本地SQLite双钱包与永久积分流水。R2正在移植手动战绩录入、积分结算、额度和连胜。当前已安装的1.0.0仍只是最小离线原型，不是完整玩法版。

完整规则与恢复清单：
- docs/OFFLINE_FEATURE_RECOVERY_PLAN.md
- docs/CURRENT_CHECKPOINT.md
- docs/PROJECT_ROADMAP.md
- docs/PHASE_R1_LOCAL_DATABASE.md
- docs/PHASE_R2_MATCH_SETTLEMENT.md

## 完整玩法范围

- 手动战绩结算、战绩积分和奖励积分
- 每局幸运转盘、真心话50题二次转盘
- 每日免费宝箱、自选心愿奖池
- 33件奖励商城，最高288元/2880积分
- 23张基础道具、8张稀有道具、6级契约、40种挑战
- N/R/SR/SSR虚拟藏宝阁
- 十级荣誉、三个心愿、徽章、21项成就、33件幸运图鉴
- 心愿树、心愿屋、纪念册
- 统一随机玩法转盘和本机指定下一次推荐

## 架构与构建

Android原生Kotlin + Jetpack Compose + SQLite，JDK 17、Gradle 8.9。业务数据完全保存在本机，不申请INTERNET权限。

GitHub Actions已收敛为一个完整流水线：Kotlin测试、Gradle编译APK、包名/网络权限/签名检查、Android 36模拟器安装和业务回归，最后上传APK Artifact。源码审计和代码修复由开发过程直接完成，不要求用户查看工作流或手动编译。

## 明确删除

- 老板/陪玩双角色和权限差异
- 注册、登录、账号绑定、消息、聊天、远程邀请
- 阿里云、API、服务器、后台同步和INTERNET权限
- 陪玩费、本金转换、退款、真实支付
- 照片、截图、相册访问及上传
- 会员、订阅、广告和远程OTA

## 当前包信息

- 包名：top.jianpushibie.wishplanet.offline
- 当前原型版本：1.0.0
- minSdk 26 / targetSdk 35 / compileSdk 35
- 1.0.0只作为原型基线；完整功能完成后才构建正式候选APK。
