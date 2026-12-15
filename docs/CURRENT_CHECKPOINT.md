# 当前工程检查点｜心愿乐园离线版

## 用户确认的产品方向（2026-12-15）
- 普通单机离线Android APK。
- 取消老板/陪玩双角色及角色权限差异。
- 删除账号注册、登录、绑定、邀请、配对、消息和聊天。
- 不连接阿里云、FastAPI、HTTPS API或任何远程服务器。
- APK不申请 `android.permission.INTERNET`。
- 保留本地积分、随机转盘、自定义选项/权重、积分流水和本地JSON备份。

## Git状态
- 旧在线工程分支保留：`work/phase-07-ui-qa-20261215-r2`
- 当前离线分支：`work/offline-standalone-20261215`
- 当前代码提交：`7d18691673eb3a9897bdfe106ed6382e4271c85e`
- 基于旧分支提交：`c6523f1a25dc648551987c5cb460379068e9fbb8`
- 未修改main、未部署服务器、未操作生产数据库。

## APK构建结果

<badge color="success">构建与模拟器验收通过</badge>

- 包名：`top.jianpushibie.wishplanet.offline`
- 版本：1.0.0 / versionCode 1
- minSdk 26 / targetSdk 35 / compileSdk 35
- APK大小：8,805,663 bytes
- APK SHA-256：`f6fb0263933ad688ff780b8274de05a87d089d3fba391896035153cec783d551`
- GitHub Actions APK Artifact：`16852888026`
- 构建Run：`49484998412`（第2次尝试成功；第1次仅因Maven Central HTTP 429限流失败，重试成功）
- Kotlin编译/单元测试Run：`49484998511`成功
- Android 36模拟器验收Run：`49484998477`成功
- APK v2签名验证成功。
- 最终合并Manifest未包含INTERNET权限；仅有AndroidX生成的DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION。

## 自动化实测

- APK安装并启动成功。
- 幸运积分转盘实际抽中+6积分。
- 积分流水生成成功。
- 强制停止应用后重新启动，积分仍为6。
- 积分记录页可读取本次抽取记录。
- 设置页显示本地备份导入/导出入口。
- 单元测试覆盖权重选择索引、非法权重、积分不为负数和整数上限。

## 当前功能

- 本地积分初始余额0；不读取旧服务器余额。
- 默认幸运积分转盘：+1至+10，权重30/24/18/12/8/6/4/3/2/1，无空奖。
- 默认普通随机选择转盘，可编辑、可删除。
- 最多20个转盘，每个2至32个选项；支持权重及正/负/0积分变化。
- 本地保留最近500条流水。
- 支持JSON备份导出/导入。
- 不接入支付、会员、广告、服务器或后台同步。

## 下一步
- 在vivo PD2551 / Android 16真机安装并检查UI、触控、转盘动画、积分持久化和备份恢复。
- 真机验收前，不宣称最终交付完成。
- APK为Gradle Debug签名，可安装测试；长期公开分发前仍需用户控制的正式签名密钥。
