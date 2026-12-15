# 心愿乐园 Offline

普通单机离线Android APK。取消老板/陪玩双角色、账号、聊天和服务器连接，但必须保留此前完整设计的游戏玩法。

## 当前真实状态

1.0.0是最小离线原型，不是完整玩法版。完整恢复清单见：
- docs/OFFLINE_FEATURE_RECOVERY_PLAN.md
- docs/CURRENT_CHECKPOINT.md
- docs/PHASE_R1_LOCAL_DATABASE.md

## 完整玩法范围

- 战绩结算、战绩积分和奖励积分
- 每局幸运转盘、真心话50题二次转盘
- 每日免费宝箱、自选心愿奖池
- 33件奖励商城，最高288元/2880积分
- 23张基础道具、8张稀有道具、6级契约、40种挑战
- N/R/SR/SSR虚拟藏宝阁
- 十级荣誉、三个心愿、徽章、21项成就、33件幸运图鉴
- 心愿树、心愿屋、纪念册
- 统一随机玩法转盘和本机指定下一次推荐

## 当前开发阶段

R1：SQLite双钱包、永久积分流水、旧数据迁移、v1/v2备份兼容、18项单元测试和Android 36模拟器验收。Kotlin编译、单元测试及Debug APK构建通过；最终修订后的模拟器回归正在执行。

## 明确删除

- 老板/陪玩双角色和权限差异
- 注册、登录、账号绑定、消息、聊天、远程邀请
- 阿里云、API、服务器、后台同步和INTERNET权限
- 陪玩费、本金转换、退款、真实支付
- 照片、截图、相册访问及上传
- 会员、订阅、广告和远程OTA

## 当前包信息

- 包名：top.jianpushibie.wishplanet.offline
- 版本：1.0.0
- minSdk 26 / targetSdk 35 / compileSdk 35
- 当前Debug包仅为最小原型，不是最终完整交付包。

Android原生Kotlin + Jetpack Compose，JDK 17、Gradle 8.9。构建时使用Maven备用镜像只用于依赖下载，不会加入APK联网能力。
