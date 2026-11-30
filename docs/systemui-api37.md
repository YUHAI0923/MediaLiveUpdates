# 小米 14 · Pixel OS 17 的 SystemUI 二进制核验

本报告对应设备提取的 `/system_ext/priv-app/SystemUI/SystemUI.apk`。AAPT 读出的包名为 `com.android.systemui`，版本为 17（versionCode 37），compileSdk、minSdk 和 targetSdk 均为 37。使用 JADX 阅读类结构，用 Android Build Tools 36 的 dexdump 核对方法体、调用位置与资源引用。下列偏移为解包后相应 DEX 内的文件偏移。

| 文件 | SHA-256 |
| --- | --- |
| SystemUI.apk（48,329,834 字节） | `2f3ecb0e5a904077bf30e143d61cd9bfb2f23e2e491e84f4910f55819e0c4094` |
| classes.dex | `3191d0d4b5979b77cb2de37f6c50fcb70ac82453f3a61ea44522ec905f0fc3d7` |
| classes2.dex | `e3ef71dce250076e1588e40868c6f1e79dca81949661f898c06c5aa847108a62` |
| classes3.dex | `dd217fc3687a49612e8f5bd3ac8bc6c2f053d2b6685820c21b757532b198c323` |

## 从媒体数据到手机状态栏

1. Dagger 的 `ReferenceSysUIComponentImpl$SwitchingProvider.get4` 构造 `MediaControlChipInteractor(CoroutineScope, MediaRepositoryImpl)`。构造函数在 classes2.dex 的 `0x5760a0` 创建初始值为 false 的 `isEnabled`，将 `_mediaControlChipModel` 指向 Legacy 数据流。协程合并两条流，以 `WhileSubscribed` 共享，初值为 null。开关为 false 时，下游收到 null。三份 DEX 的直接字段引用中未找到把该开关置为 true 的路径。
2. 在增改或移除播放器后，`MediaCarouselController` 取 `MediaPlayerData.getFirstActiveMediaData()`，调用 `updateMediaControlChipModelLegacy(MediaData): void`。后者位于 classes2.dex 的 `0x576130`，写入 Legacy 模型或清空流。`MediaControlChipModel` 同时保留 Legacy 和 Compose 两个类型。
3. `MediaControlChipViewModel` 的映射协程读取模型。模型或歌名缺失时生成 Hidden。可显示时使用 `QuickActionChipId.MediaControl` 生成 PopupChip，其内容类型为 `ChipContent.IconOnly`。歌名参与判定，这个分支没有渲染歌名文本。
4. 每显示屏的 `StatusBarPopupChipsViewModel` 保留媒体胶囊的延迟委托和组合多个快捷操作的派生状态。手机侧 `HomeStatusBarViewModelImpl` 初始化时为弹窗胶囊工厂创建 Lazy，随后丢弃返回值。对 `useDesktopStatusBar` 创建的委托也未保存。手机状态栏实际绘制的是另一条进行中活动胶囊链 `OngoingActivityChipsKt.OngoingActivityChips`。
5. `DesktopInteractor` 在初始化和配置变化时读取布尔资源 `config_useDesktopStatusBar`（`0x7f05006d`），APK 的默认值为 false。设备报告的 `desktop_av_controls_popup`、`notification_chip_from_compact_content` 和 rich ongoing 开关，与这个资源、Interactor 开关、手机侧订阅以及点击实现分别处在不同位置。

## 点击、播放器与输出

`QuickActionChipModel$PopupChip` 的 `togglePopup` 函数体位于 classes2.dex 的 `0x578138`。它只检查 Context 和 RectF 参数类型并返回 Kotlin Unit。`MediaControlPopupViewModel` 没有字段或方法。检查三个 DEX 的直接引用，未发现 UI 消费该回调并挂载媒体弹窗的实现。`MEDIA_CAROUSEL_LOCATION_STATUS_BAR_POPUP` 可在 `MediaUiEvent` 枚举的初始化中定位。该常量用于事件记录。

原生轮播的生命周期完整。`MediaCarouselController.addOrUpdatePlayer` 将媒体数据绑定到 `MediaControlPanel.bindPlayer`，并通过 `MediaPlayerData` 管理面板。移除时控制器会移除视图、调用 `MediaControlPanel.onDestroy()`，再更新首个活跃媒体模型。直接搬动现有轮播视图会干扰该宿主对挂载和回收的管理。

输出设备切换有独立链路。`com.android.systemui.media.dialog.MediaOutputDialogManager.createAndShow` 在 classes2.dex 的 `0x289e98`，参数包含用户、包名、会话令牌、转场控制器和切换类型。目标清单声明了 `MEDIA_CONTENT_CONTROL`。模块使用按媒体应用取实例的公开 `MediaRouter2` API 请求系统显示选择器，运行时检查 SystemUI 权限及系统返回值。

## 本版接入选择与验证范围

局部胶囊使用已核验的 `com.android.systemui.statusbar.phone.PhoneStatusBarView.onAttachedToWindow(): void`（classes2.dex，`0x4fbd84`）。设备布局包含 `status_bar_start_side_container`、`status_bar_start_side_content`、`status_bar_start_side_except_heads_up` 和 `start_side_notif_and_chip_container`。状态栏代码还会在行内动态插入 ComposeView。模块按实际视图尺寸决定是否有空位，点击后在状态栏下方打开自己的播放器，播放操作发给所选 MediaSession。

这份静态核验确认了接入签名、布局结构、原生媒体快捷操作的限制和选择备选方案的依据。实际触摸、布局尺寸、第三方应用提供的操作、音频路由、系统界面重启后的表现及稳定性仍需在设备上验证。
