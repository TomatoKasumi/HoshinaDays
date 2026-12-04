# 星奈手帐 HoshinaDays

一款中文、离线优先的二次元个人手帐 Android 应用，包含每日计划、个人账本、多账户资产和互动宠物“哈基米”。

当前源码版本标记为 **v1.5.0**，包含「说一句」及腾讯云语音输入。

## 功能

- **每日计划**：按日期新增、编辑、删除、完成勾选和完成进度。
- **个人账本**：收支分类、月份统计、CSV 账单导入、流水多选与批量删除。
- **资产管理**：现金、支付宝、微信、银行卡及自定义账户；多行余额录入和逐账户平账校准。
- **自动记账辅助**：在本机尝试识别支付宝、微信、拼多多、抖音、淘宝等应用的明确支付成功通知；识别结果先进入待确认，不会直接修改余额。
- **互动宠物**：哈基米可拖动、记忆位置，点击会切换表情、动画和对话。
- **本地数据**：Room 数据库，无账号体系，无广告，无统计埋点。

## 说一句

在底部选择「说一句」，填写自己的 DeepSeek API Key，然后输入或口述待办与收支。确认转写文字后点击「发送」，逐条编辑草稿、选择记账账户，再保存选中的记录。API Key 通过 Android Keystore 加密保存在本机，下次启动时可以继续使用，也可以在「说一句」中解除绑定。

可在「语音方式」中绑定腾讯云语音识别 SecretId 和 SecretKey。App 自行录制最长约 30 秒的音频，发送腾讯云做普通话转写，录音缓存会在本次录制结束、取消或离开时清理。语音识别服务需单独开通。也可切换到设备的本机或系统语音服务，或继续用键盘。

## 界面

![说一句：同时输入一笔支出和一项待办](docs/images/quick-input.png)

| 计划与宠物 | 账本与资产 |
| --- | --- |
| ![计划页](docs/images/plans-v1_4.png) | ![账本页](docs/images/ledger-v1_4.png) |

## 安装

- Android 8.0（API 26）及以上。
- 本仓库提供源码。运行下方构建命令可生成标准版调试 APK。正式安装包可在 [v1.5.0 Release](https://github.com/TomatoKasumi/HoshinaDays/releases/tag/v1.5.0) 下载。
- 覆盖升级需要相同签名；卸载会清除本地记录。

## 隐私与识别边界

- 「说一句」使用网络连接 DeepSeek，发送主动提交的输入文字、当前日期和时区。腾讯云模式将音频发送给腾讯云转写，本机语音模式在设备上转写，系统语音模式可能将音频发送给设备的语音服务。手动录入、资产管理和支付通知识别在本机运行。
- DeepSeek 和腾讯云凭据由用户自行绑定，经 Android Keystore 保护后保存在设备上。可在「说一句」中分别解绑；如需撤销凭据，请在对应服务控制台操作。麦克风仅在语音输入时使用。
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

- 动漫贴纸来源：[AI 小抽屉](https://aicubby.app/zh/resources/stickers)，up主是小伙伴ko，素材仅用于开源免费项目。
- 大肥鱼变体仅参考 [dafeiyu-pet](https://github.com/Sc111213/dafeiyu-pet) README 中的悬浮窗概念；参考仓库检查时未提供源码、图片或许可证，肥鱼矢量形象为本项目原创。

## 验证

standard 版本通过 JVM/Robolectric 单元测试、Compose 界面流程测试、Android Lint 和 APK 签名校验。真实设备上的通知样式、系统键盘、触摸体验和厂商系统差异仍需要在安装后确认。
