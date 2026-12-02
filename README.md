# 星奈手帐 HoshinaDays

一款中文、离线优先的二次元个人手帐 Android 应用，包含每日计划、个人账本、多账户资产和互动宠物“奈奈”。

当前发布版本：**v1.4.0 standard**。

## 功能

- **每日计划**：按日期新增、编辑、删除、完成勾选和完成进度。
- **个人账本**：收支分类、月份统计、CSV 账单导入、流水多选与批量删除。
- **资产管理**：现金、支付宝、微信、银行卡及自定义账户；多行余额录入和逐账户平账校准。
- **自动记账辅助**：在本机尝试识别支付宝、微信、拼多多、抖音、淘宝等应用的明确支付成功通知；识别结果先进入待确认，不会直接修改余额。
- **互动宠物**：奈奈可拖动、记忆位置，点击会切换表情、动画和对话。
- **本地数据**：Room 数据库，无账号体系，无广告，无统计埋点。

## 界面

| 计划与宠物 | 账本与资产 |
| --- | --- |
| ![计划页](docs/images/plans-v1_4.png) | ![账本页](docs/images/ledger-v1_4.png) |

## 安装

- Android 8.0（API 26）及以上。
- 全新安装请使用 `HoshinaDays-v1.4.0-standard-release.apk`。
- 已安装 v1.0–v1.3 Debug 版且希望保留数据的用户，可使用 `HoshinaDays-v1.4.0-standard-debug.apk` 覆盖升级，它沿用旧 Debug 签名。
- Debug 兼容包与正式发布包的签名不同，不能直接互相覆盖。切换到正式发布包需要先卸载旧 Debug 版，**卸载会清除本地数据**。
- 安装时按 Android 系统提示允许来自此来源的应用。使用同一签名密钥的后续版本可覆盖升级。

## 隐私与识别边界

- 应用不申请网络权限，不上传计划、账单或通知内容。
- 通知识别需要用户主动开启 Android“通知使用权”。
- 通知识别只分析通知中的文本和金额，不读取支付账号密码，也不能读取支付宝、微信或银行卡实时余额。
- 不同应用和系统版本的通知格式可能变化，**无法保证所有应用、所有通知都能识别**。聊天、退款、营销、方向不明或多金额通知会被跳过；每笔识别结果都应先审核再入账。
- 官方 CSV 导入支持常见支付宝/微信格式及 UTF-8、UTF-16、GB18030 编码；ZIP/XLSX 需先解压或另存为 CSV。
- 卸载应用会删除本地数据，请自行保留重要账单。

## 构建

需要 JDK 17 和 Android SDK 35。

```powershell
.\gradlew.bat testStandardDebugUnitTest
.\gradlew.bat assembleStandardDebug
.\gradlew.bat lintStandardDebug
```

项目保留 `standard` 和 `dafeiyu` 两个 product flavor。本仓库 Release 只发布 standard；大肥鱼变体是独立桌宠实验版本，使用不同 applicationId。

正式签名通过本机环境变量提供，不把密钥写入源码：

```powershell
$env:HOSHINA_STORE_FILE = 'D:\path\to\release.jks'
$env:HOSHINA_STORE_PASSWORD = '<store-password>'
$env:HOSHINA_KEY_ALIAS = '<key-alias>'
$env:HOSHINA_KEY_PASSWORD = '<key-password>'
.\gradlew.bat assembleStandardRelease
```

## 素材与参考

- 动漫贴纸来源：[AI 小抽屉](https://aicubby.app/zh/resources/stickers)。素材由项目使用者确认已取得个人使用授权；本仓库仅用于个人私有项目管理，不代表素材可以再次公开分发。
- 大肥鱼变体仅参考 [dafeiyu-pet](https://github.com/Sc111213/dafeiyu-pet) README 中的悬浮窗概念；参考仓库检查时未提供源码、图片或许可证，肥鱼矢量形象为本项目原创。

## 验证

standard 版本通过 JVM/Robolectric 单元测试、Compose 界面流程测试、Android Lint 和 APK 签名校验。真实设备上的通知样式、系统键盘、触摸体验和厂商系统差异仍需要在安装后确认。
