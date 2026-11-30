# Media Live Updates 2.0.0

为小米 14（houji）Pixel OS 17 设计的 LSPosed 媒体胶囊试用版，包名为 `io.medialiveupdates`。解锁后播放音乐，模块在默认显示屏状态栏的剩余空间显示曲目。点击可展开媒体播放器。总开关默认关闭。

**适配状态**　已核验小米 14 提取的 SystemUI 17。原生媒体快捷胶囊只生成图标，手机状态栏没有订阅该快捷操作，其弹窗点击回调直接返回。本版在已核验的状态栏宿主中放置局部胶囊，以标准 MediaSession 驱动展开播放器，并调用系统输出选择器。实机显示、触控和稳定性尚待验证。[目标 APK 逆向核验](docs/systemui-api37.md)

## 安装与启用

1. 安装本版本已签名的 APK。使用 ADB 时，可在 APK 所在目录运行 `adb install -r MediaLiveUpdates-v2.0.0.apk`。若提示 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`，表示签名不同。先在 LSPosed 停用旧模块并重启，再卸载旧版、安装新版。卸载会清除模块设置。
2. 打开 LSPosed 管理器，在「模块」中启用 **Media Live Updates**。作用域仅勾选「系统界面 / System UI」（`com.android.systemui`）。若列表过滤了系统应用，先在管理器中显示系统应用。
3. 重启设备，解锁后打开 **Media Live Updates**，启用「启用媒体胶囊」。后续调整模块设置会通知已加载的 SystemUI。
4. 启动音乐应用并播放歌曲。点击胶囊展开，再点击播放器外部收起。v2 已移除 v1 的模拟通知服务。安装及使用无需通知使用权、通知权限或悬浮窗权限，也无需刷写系统分区。

## 设置

| 设置 | 默认 | 作用 |
| --- | --- | --- |
| 启用媒体胶囊 | 关 | 总开关。关闭后收起播放器，移除模块视图并解除媒体会话监听。 |
| 显示歌曲名称 | 开 | 在空间足够时显示曲名。窄区域只显示图标。 |
| 显示专辑封面 | 开 | 优先显示音乐应用提供的封面。胶囊可回退到应用图标，缺少可读取封面时播放器可省略封面。 |
| 暂停后自动隐藏 | 开 | 隐藏暂停会话。关闭后，有播放中会话时仍优先显示播放中的会话。 |
| 启用展开播放器 | 开 | 允许点击胶囊打开播放器。 |
| 调试日志 | 关 | 输出模块诊断事件。可使用 `adb logcat -s MediaLiveUpdates` 查看。 |

设置页同时显示模块版本、当前 Android 版本及最近一次 SystemUI 报告。报告有时间戳。超过五分钟、重启后或无法核实开机次数时会标为历史记录。显示「已接入状态栏」表示宿主布局通过检测，歌曲、触控和设备切换仍需在手机上分别测试。

## 播放器行为与限制

- 媒体数据来自 `MediaSessionManager` 和 `MediaController` 回调。多个会话并存时，播放、快进及快退优先，其次为缓冲或连接，最后是允许保留的暂停会话。同优先级使用系统提供的会话顺序。
- 读取曲名、歌手、封面和播放状态。根据应用声明的动作启用上一首、播放/暂停、下一首与拖动进度。直播、未知位置或无有效时长的媒体可缺少可用进度。进度定时刷新限于已展开的播放界面。
- 收藏、歌词等按钮直接来自音乐应用发布的 `PlaybackState.CustomAction`，最多显示 16 个具名操作。点击后把原始操作发回该会话。QQ 音乐、网易云音乐、Spotify、Apple Music 的具体版本及各项操作均待实机验证。
- 输出切换通过 `MediaRouter2` 请求当前音乐应用的系统输出选择器。SystemUI 需要具备对应权限，ROM 需要支持该接口。请求被拒或不能打开时，该入口会隐藏。
- 胶囊使用 Android View、系统动态配色和圆角。展开面板使用状态栏窗口内的 `PopupWindow`。点击外部、状态栏脱离或环境变化会收起面板。目标 ROM 的原生播放器动画与 OEM 布局细节未验证。
- 只在已解锁、亮屏且有兼容状态栏布局时显示。原生通话或其他进行中胶囊、悬浮通知占位、时钟隐藏或可用宽度不足时让出位置。代码不覆盖右侧隐私指示器。横竖屏、系统界面重启、锁屏与解锁、多会话切换、触控冲突和耗电均需设备测试。

## 接入点和逆向证据

入口使用 Xposed API 82，仅在 `com.android.systemui` 主进程的 API 37 系统上安装状态栏 Hook。设备 DEX 确认了 `PhoneStatusBarView.onAttachedToWindow(): void`，资源表和布局确认了时钟与通知区域的层次。运行时再次检查签名、默认屏幕及视图结构。屏幕锁定、后台用户或空间不足时收起局部视图。进入桌面状态栏配置时隐藏模块胶囊。

目标 ROM 动态在通知区域前插入呈现系统进行中胶囊的 ComposeView。模块把原生视图实测宽度留给系统，只在剩余区域布置自己的胶囊。圆角、图标尺寸、文字间距和高度读取宿主资源。播放器使用系统媒体按钮图标、动态配色和框架弹窗动画。模块不改写系统功能开关或原方法返回值。完整记录包括媒体 Flow、桌面资源、点击调用及轮播的装载和回收。[查看 DEX 核验记录](docs/systemui-api37.md)

## 故障排查与恢复

- **没有胶囊**　先确认系统版本为 API 37、模块作用域正确且启用后已重启。解锁后播放一首持续播放的歌曲，观察设置页的报告与时间。若已有通话胶囊、悬浮通知或状态栏空间紧张，待它们消失后再试。
- **提示缺少兼容接入点**　记录 ROM 版本和设置页状态即可定位适配范围。继续修改系统开关无法验证视图签名。诊断日志如需分享，请先移除个人信息。
- **界面还能操作**　先在模块设置中关闭「启用媒体胶囊」。若需完全停用，在 LSPosed 中关闭本模块或取消其 SystemUI 作用域并重启设备。
- **系统界面反复重启**　若此前已授权 USB 调试并能从电脑连接，可运行下面两行，禁用模块应用并重新启动设备。下列命令适用于安装模块的主用户 0。设备恢复后在 LSPosed 中停用模块。需要重新配置时先保持 LSPosed 中模块关闭，再运行 `adb shell pm enable --user 0 io.medialiveupdates`。若 ADB 不可用，请采用已安装 Root 框架文档中的安全模式或模块停用流程。

```sh
adb shell pm disable-user --user 0 io.medialiveupdates
adb reboot
```

## 构建、校验与下载

项目使用 AGP 8.10.1、Gradle 8.11.1、Java 17 源码级别，CI 使用 Temurin 17。安装 Android SDK Platform 36、Build Tools 35.0.0 和 36.0.0，并将 `ANDROID_HOME` 指向 SDK。编译 SDK、目标 SDK 与最低安装 SDK 均为 36。模块另外在运行时检查 API 37。

```sh
gradle --console=plain :app:lintDebug :app:lintRelease :app:testDebugUnitTest :app:assembleRelease
gradle :app:assembleDebug
```

用于本地试装的调试签名包位于 `app/build/outputs/apk/debug/app-debug.apk`。`assembleRelease` 的本地产物 `app/build/outputs/apk/release/app-release-unsigned.apk` 需要签名后才能安装。使用 Build Tools 的 `apksigner verify --verbose --print-certs 文件名.apk` 可检查签名。

推送到 main、向 main 发起 PR，或手动运行 **Build APK**，会执行 Debug/Release Lint、JVM 单元测试、Release 打包、签名、包名/版本与对齐校验。成功运行页面的 **Artifacts → MediaLiveUpdates-v2.0.0** 包含 APK 与 SHA-256。单元测试用于验证会话优先级和状态栏空间判定，无法验证 SystemUI 进程行为。[GitHub Actions 构建记录](https://github.com/YUHAI0923/MediaLiveUpdates/actions/workflows/build.yml)

推送 `v2.0.0` 标签，或在 main 的发布提交信息中写入 `[publish-v2.0.0]`，可在构建成功后发布预发行版。维护者可为发布构建配置以下仓库 Secrets，`MLU_KEYSTORE_BASE64`、`MLU_STORE_PASSWORD`、`MLU_KEY_ALIAS` 和可选的 `MLU_KEY_PASSWORD`。缺少整套发布凭据时，CI 为该次构建生成临时证书。提供不完整的必需字段会导致构建失败。正式密钥和密码应保存在仓库之外。跨构建签名可能不同，可从对应运行摘要核实签名模式，并与 SHA-256 文件对照。[预发行版与 APK 附件](https://github.com/YUHAI0923/MediaLiveUpdates/releases)
