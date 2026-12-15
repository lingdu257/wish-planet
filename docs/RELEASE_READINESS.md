# 离线APK发布准备

## 构建身份
- 包名：`top.jianpushibie.wishplanet.offline`
- 版本：1.0.0
- APK：`android/app/build/outputs/apk/debug/app-debug.apk`
- APK SHA-256：`f6fb0263933ad688ff780b8274de05a87d089d3fba391896035153cec783d551`
- GitHub Artifact：`16852888026`
- 当前APK为Gradle Debug签名，可安装测试；正式长期分发前仍应建立用户可控的正式签名密钥。

## 已通过
- [x] `:app:testDebugUnitTest`
- [x] `:app:assembleDebug`
- [x] `aapt dump badging`包名核验
- [x] `aapt dump permissions`确认没有INTERNET
- [x] `apksigner verify`v2签名核验
- [x] Android 36模拟器启动/抽取/本地持久化验收

## 尚未通过/待完成
- [ ] vivo Android 16真机验收
- [ ] 真机备份导入/导出完整往返测试
- [ ] 真机横竖屏、字体放大、连续抽取和性能验收
- [ ] 正式签名密钥与长期发布包

## 不允许
- 不配置阿里云域名、API地址、Token或网络客户端。
- 不请求INTERNET权限。
- 不把Debug测试签名误称为用户正式发布签名。
- 不把模拟器测试冒充真机验收。
