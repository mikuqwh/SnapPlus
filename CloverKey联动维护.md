# SnapPlus 与四叶键联动维护说明

适用起点为 SnapPlus 1.4.1 和四叶键 0.9.2。交给后续开发者时，请同时提供这份说明和包含 `CloverActionActivity.kt` 的 SnapPlus 源码。仅在旧版 1.4.0 上改长截屏再覆盖安装，会丢掉联动入口。

> **给接手的 AI**
> 请先读本文和 `CloverActionActivity.kt`。可以重写长截屏的拼接、滚动检测、预览、取消与保存逻辑。保留下面六条外部动作、调用方校验和回执语义。内部接口改名时同步调整适配层。完成后报告构建结果和逐项验证情况，不要把收到请求当成截图成功。未经用户授权不要在真实页面截图、录屏或改动签名密钥。

**真机基线**
国行一加 15 上，配套版本已经由用户确认侧键截图、录屏开始和再次按键停止正常。1.4.3 实测手动滚动后自动拼接预览、解锁恢复、录屏暂停继续和流体云。1.4.4 与四叶键 0.9.3 已实测侧键贴相册最新图片、打开自定义贴图、临时标注和上滑关闭。默认模式和异常路径仍需按文末步骤单独复测。

## 1. 必须保持兼容的接口

| 项目 | 必须保留的内容 |
| --- | --- |
| SnapPlus 包名 | `app.mikun.snapplus`，与 Kotlin 类所在包不同 |
| 四叶键包名 | `dev.flowplus.onekey` |
| 显式组件 | `app.mikun.snapplus/com.zeshan.securesnap.CloverActionActivity`。即使内部迁移，旧组件也要能接收请求 |
| 清单 | SnapPlus 的 `AndroidManifest.xml` 声明上述 Activity，保留 `exported="true"`、透明主题、空 taskAffinity、排除最近任务、不保留历史和对四叶键的包可见性声明。四叶键也要保留对 SnapPlus 的查询 |
| 调用方式 | 四叶键 `SnapLink.kt` 通过显式 Intent 和 `ActivityOptions.setShareIdentityEnabled(true)` 启动。当前联动需 Android 15 及以上，无需添加控制中心磁贴、开启无障碍或依赖控制中心布局 |
| 接收确认 | Intent 中的 `receipt` 是可选的 `android.os.ResultReceiver`。核验调用方、屏幕和动作通过后，尽快执行一次 `send(1, null)`。四叶键等待 3 秒。回执仅表示接收，文件成功与否由 SnapPlus 通知用户 |
| 数据边界 | 四叶键不接收图片、视频、文件路径、屏幕内容或授权凭据。不要为了联动导出内部截图或录屏组件 |

| 四叶键规则 ID | 完整 Intent action | 请求语义 |
| --- | --- | --- |
| `SNAP_SHOT` | `app.mikun.snapplus.clover.SHOT` | 仅截当前画面一次，不受默认模式影响 |
| `SNAP_LONG` | `app.mikun.snapplus.clover.LONG` | 从当前应用开始长截屏，交给 SnapPlus 接管后续交互 |
| `SNAP_VIDEO` | `app.mikun.snapplus.clover.VIDEO` | 空闲时倒计时开始，倒计时中再次触发取消，录制中再次触发停止并保存，保存中不重复启动 |
| `SNAP_TILE` | `app.mikun.snapplus.clover.DEFAULT` | 兼容原有「SnapPlus 磁贴」规则。空闲时跟随 `CaptureMode.get`，录屏中优先处理停止。不要改回模拟点击磁贴 |
| `SNAP_PIN_LATEST` | `app.mikun.snapplus.clover.PIN_LATEST` | 贴系统相册中最新入库的一张本地图片，包括其他应用保存的图片。不能改成只从 SnapPlus 图库取图 |
| `SNAP_PIN_PICKER` | `app.mikun.snapplus.clover.PIN_PICKER` | 通过内部 `launchPin` 打开 `PinShortcutActivity` 选择页，用户自行选择屏幕区域、整图或相册局部 |

### 贴图能力协商

SnapPlus 1.4.4 起，必须在桥接 Activity 上保留整数元数据 `app.mikun.snapplus.clover.PIN_API = 1`。四叶键 0.9.3 起用 `GET_META_DATA` 检测。可信旧版缺少该字段时只开放原来的四个动作，已有贴图规则提示升级。不要为了增加贴图入口导出选图组件或接受外部路径。

两条贴图分支都应在截屏服务就绪检查之前处理，仍须通过原有调用方、锁屏、忙碌状态和回执校验。最新图片需用户显式启用、允许悬浮窗并授予完整图片权限。只在请求时按 `DATE_ADDED DESC, _ID DESC` 查询一张非待写入、非回收站、非空图片。部分权限、无权限或空相册都不要回退到旧图或截屏。不将 URI、路径、图像写入回执或日志。普通手选照片不需要完整图片权限。

**跨进程回执的实测陷阱**
四叶键的匿名 `ResultReceiver` 子类只在四叶键进程存在。发送前要在本地用 `writeToParcel` 写入，再用 `ResultReceiver.CREATOR.createFromParcel` 生成系统类实例 `wireReceipt`，只把这个实例放入 Intent。否则 SnapPlus 读取 extras 会抛出 `BadParcelableException / ClassNotFoundException`，此时系统日志虽然有 START，设备上却没有截图或录屏。接收端对异常数据应终止本次请求，不能崩溃或误触发。禁止把其他应用私有的 Parcelable 类放进请求。

不要复用上表的字符串表达新行为。新增动作请在双方追加映射。若需要破坏性变更，先给 SnapPlus 增加兼容入口，再更新四叶键。未知 action 必须拒绝，禁止回退到自动截屏。

## 2. 改长截屏时，哪些可以动

目前调用链为 `CloverActionActivity → Take.now(app, "clover", scroll = true) → SnapClient.snap → LongScroll.begin`。`Take` 定义在 `OrbService.kt`。这个路径从用户当前页面进入，不经过控制中心。

- 可重写首屏缓存、去重、拼接、滚动步长、工具条、文件输出，内部函数名也可以变。保留 `LONG` 请求最终进入新版长截屏流程。如果新接口自行截首屏，去掉旧的重复取图，避免首屏保存两次。
- 保证四叶键菜单和透明入口退出后再获取首屏。在异步任务中复查锁屏状态，避免截到黑屏、锁屏、控制中心、自己的预览或工具条。不要让接收 Activity 的销毁取消已交接的任务。
- 需要悬浮窗、截屏服务或授权时明确提示。失败、取消或保存结束后释放忙碌状态和窗口，允许下一次操作。不要静默改为普通截屏。
- 若重构录屏，同步检查 `Recorder.start`、`Recorder.stop`、`Recorder.state` 的适配，尤其是倒计时取消和服务正在保存的状态。
- `SnapTileService` 与 `TileModeActivity` 继续负责现有磁贴操作和默认模式选择。修改磁贴 UI 不应影响三种直达动作。

## 3. 身份校验和升级

- 接收端在任何操作前检查系统提供的 `launchedFromPackage`、`launchedFromUid`、安装包 UID、签名、亮屏和解锁状态。拒绝来源不明、重建重放或不认识的动作。不要从 Intent extras 读取所谓的调用者身份。直接用 adb 启动组件不属于有效的端到端测试。
- 双方接受相同签名，或各自代码中已认可的对端签名。SnapPlus 的 `CLOVER_CERT` 对应四叶键签名，四叶键的 `releaseCert` 对应 SnapPlus 签名。现有安装请使用原签名、递增 versionCode。若更换签名，先核验新证书、规划更新两端，不能删掉校验。其他电脑生成的调试签名可能不同。
- 原签名配置保存在本地。不要提交、打包或向其他 AI 提供私钥、密码、keystore 或签名属性文件。没有原签名时不要卸载用户版本来绕过覆盖安装失败。
- 四叶键只在检测到可信且启用的 SnapPlus 联动组件时列出动作。旧版会显示升级提示，未安装时搜索也不应出现。旧规则在缺少接收方时应提示，不应换成其他动作。

## 4. 先跑接口检查

在 SnapPlus 根目录运行下列命令。第一条只查 SnapPlus，第二条可选，把路径改成四叶键源码目录，检查两端的组件名、动作映射、身份与回执约定。只需 Python 3，无第三方依赖，不会连接手机。

```powershell
python .\tests\CheckCloverLink.py
python .\tests\CheckCloverLink.py "D:\Android\FlowPlus-OneKey"
```

这是基于文件与关键字的静态检查。内部代码改写后如有误报，请先审查新旧行为是否等价，再同步更新脚本。通过检查仍需做下面的真机验证。

## 5. 提交前核对

1. 在 SnapPlus 项目运行 `.\gradlew.bat :app:assembleRelease`，确认签名与用户安装版一致。配套四叶键运行 `.\gradlew.bat :app:assembleDebug :app:lintDebug` 和 `.\tests\replay.ps1`。检查变更，确认没有把本地密钥或用户文件打包。
2. 用可公开的长文测试页，双方均已按需授权。保持未添加磁贴，分别测试侧键直接执行、菜单选择。先验证截图内容为原页面，接着验证长截屏能接第二屏、取消、重新开始、保存，且首屏只出现一次。
3. 录屏分别验证倒计时取消和录制后再按停止。修改默认模式后试旧「SnapPlus 磁贴」规则，再试指定动作，确认互不影响。
4. 在测试设备核验锁屏、陌生调用方、未知动作、服务未就绪、缺少悬浮窗权限。不能开始意外采集，也不能卡死。安装、禁用、重新启用后复查动作列表，勿在用户主机卸载清数据。
5. 四叶键「试按记录」无触发记录先查规则和监听。有「未响应」查版本、证书、调用身份、组件注册及后台启动权限。有「已接收」但没有文件时，查 SnapPlus 的服务、授权、长截屏流程和保存目标。
6. 使用新保存的非敏感测试图，确认「贴最新图片」包含其他应用保存的图片，视频不参与排序。关闭照片权限后只提示，手动「自定义贴图」仍可打开。验证未启用截屏服务时手动相册贴图可用。旧版 SnapPlus 只显示原有四个动作。
