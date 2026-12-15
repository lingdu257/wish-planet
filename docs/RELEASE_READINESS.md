# 离线APK发布准备

## 构建身份
- 包名：`top.jianpushibie.wishplanet.offline`
- 版本：1.0.0
- APK：`android/app/build/outputs/apk/debug/app-debug.apk`
- Debug APK 使用 GitHub Actions 自动签名，可直接安装用于测试；正式长期分发前仍应建立用户可控的正式签名密钥。

## 必须通过
- [ ] `:app:testDebugUnitTest`
- [ ] `:app:assembleDebug`
- [ ] `aapt dump badging`包名核验
- [ ] `aapt dump permissions`确认没有 INTERNET
- [ ] `apksigner verify`签名核验
- [ ] Android 36模拟器启动/抽取/本地持久化验收
- [ ] vivo Android 16真机验收

## 不允许
- 不配置阿里云域名、API地址、Token或网络客户端。
- 不请求INTERNET权限。
- 不把Debug测试签名误称为用户正式发布签名。
- 不把模拟器测试冒充真机验收。
