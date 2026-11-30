# Primelis - TV

给安卓电视（TCL / 雷鸟 等）做的**开机第一屏**：开机直接进这个页面，两条路自己选——看直播，或者进你自己的应用。

![首页](docs/01-home.jpg)

## 它解决什么问题

电视自带桌面广告多、入口乱，老人容易迷路。Primelis 把开机后第一眼变成一句话：

> **看什么？** → 直播 / 我的应用

- 老人点「直播」直接进 CCTV / 卫视
- 你自己点「我的应用」，里面是你亲手挑的 App、亲手排的顺序
- 背景可以换成动态视频或静态图片，**内置 3 段视频 + 6 张图**，装完就能选

## 功能

| 功能 | 说明 |
| :--- | :--- |
| 开机第一屏 | 支持的 TCL 固件直接打开 Primelis，开机广播和守护兜底 |
| 一键直播 | 跳转到 SwiftTV（需自行安装）播放 CCTV / 卫视 |
| 我的应用 | 自己添加 / 移除 / 排序 / 卸载已装应用，网格展示 |
| 移动模式 | 选中应用按菜单键 →「移动」→ 方向键挪位置 → OK 确认 |
| 更换背景 | 菜单键打开「选择主题」：内置主题 / 电视上的视频 / 图片 |
| 系统桌面 | 右下角按钮，放行 10 分钟回 TCL 桌面 |

![我的应用](docs/02-apps.jpg)
![选择主题](docs/03-themes.jpg)

## 演示视频

[media/primelis-demo.mp4](media/primelis-demo.mp4)（约 85 秒）

## 安装

### 方式一：U 盘

把 `apk/Primelis-TV-1.0.apk` 拷到 U 盘，插电视，用文件管理器安装。

> TCL 固件可能会拒绝第三方安装器，这时用方式二。

### 方式二：多屏互动 / 电视助手

用电视自带的「多屏互动」「电视助手」一类应用，选择本地 APK 安装（电视上要按一次「同意」）。

### 方式三：adb（适用于允许 adb 安装的机型）

```bash
adb connect <电视IP>:5555
adb install -r apk/Primelis-TV-1.0.apk
```

装完建议补这几条（缺了功能会打折）：

```bash
# 允许后台弹页面（主页键接管需要）
adb shell appops set app.tvkit.modeswitch SYSTEM_ALERT_WINDOW allow
# 允许亮屏后恢复 Primelis 自己的无障碍服务
adb shell pm grant app.tvkit.modeswitch android.permission.WRITE_SECURE_SETTINGS
# 电池优化白名单
adb shell cmd deviceidle whitelist +app.tvkit.modeswitch
```

然后在电视上：

1. 设置 → 无障碍 → 打开 **开机守护**
2. 电视管家 / 安全卫士 → 自启动 → 允许 **Primelis - TV** 自启动
3. 打开应用，在「我的应用」里把常用 App 加进去

## 关于 TCL 固件

TCL MT5879 国行版通过多屏互动安装。支持「开机进入」的固件读取 `system` 下的 `boot_app_mode` 和 `boot_app_componentname`，可由固件直接打开 Primelis。守护用于返回首页，待机时暂停并退出无障碍服务，亮屏稳定后恢复。[TCL 开机与待机配置及验证](docs/tcl-boot.md)

## 兼容性

- Android 5.0+（`minSdk 21`），主要面向 Android 9–12 的国产电视
- 已在 TCL MT5879（Android 11）实机跑通
- 直播功能依赖第三方 App **SwiftTV**，本项目不包含它

## 致谢

桌面交互与「无障碍守护」思路参考了开源项目 [Aerial](https://github.com/pengchujin/aerial-tv)（MIT）。



## 直播从哪来（重要）

Primelis **本身不是播放器**。它的「直播 · 央视 / 卫视」只是一次跳转：

```
Primelis 首页 → 点「直播」→ 启动 SwiftTV（app.swifttv.player）→ 播放它订阅的 m3u 频道表
```

所以想让直播能用，需要两样东西：

1. **SwiftTV**（第三方 IPTV 播放器，必须另行安装）
2. **一份频道表**（m3u / m3u8），SwiftTV 不内置频道

### 1. SwiftTV

- 包名 `app.swifttv.player`，我们实机验证的版本是 **0.4.4**
- 工具包内自带安装包：`tv-live-kit/assets/SwiftTV-0.4.4.apk`（本仓库不分发第三方 APK，请从作者渠道获取）
- 装好后它会成为 Primelis 的直播后端，Primelis 只负责"开机把你送到它的直播画面"

### 2. 频道表（m3u）

本仓库附带一份实机可用的频道表：[playlist/cctv-weishi-ipv4.m3u](playlist/cctv-weishi-ipv4.m3u)
（3239 行，央视 + 卫视多线路，IPv4）

更多频道表可以看社区整理的合集：

- **[youhunwl/TVAPP](https://github.com/youhunwl/TVAPP)** —— 里面有一个「直播源」章节，收集了多套可用的 m3u 订阅地址（含游魂直播源等），也有各类电视直播 App 的下载入口
- 该项目主要面向 TVBox / 影视仓一类的壳，同时把这些源整理成可直接粘贴的链接

### 怎么导入

**方式一：工具包脚本（推荐，不用遥控器打字）**

```bat
run-push.cmd -TvIp 192.168.112.52 -Url assets\cctv-weishi-ipv4.m3u
```

脚本会用 SwiftTV 的 `swifttv_push_b64` ADB intent 把整份频道表直接灌进去。

**方式二：SwiftTV 里粘贴**

打开 SwiftTV → 找到「订阅 / 频道列表」入口 → 粘贴 m3u 地址（本机文件或 http 链接均可）。

## 电影和剧集点播

推荐用 FongMi 影视电视版。已在雷鸟 MT5879 上安装 32 位版本并完成试播。可以从 Primelis 的「我的应用」打开「影视」。[安装、点播配置和真机记录](docs/fongmi.md)

## 遥控器操作

| 位置 | 操作 | 作用 |
| :--- | :--- | :--- |
| 首页 | OK | 进「直播」或「我的应用」 |
| 首页 | **菜单键** | 直接打开「选择主题」换背景 |
| 首页右下角 | 更换背景 / 默认背景 / 系统桌面 / 守护状态 | 换背景、恢复默认、放行 10 分钟回 TCL 桌面、看守护是否在跑 |
| 应用网格 | OK / 菜单键 / 「+」磁贴 | 打开应用 / 移动·移除·卸载 / 添加应用 |
| 移动模式 | 方向键 | 左右 ±1、上下 ±5；OK 确认，返回取消 |

## 内置素材

APK 里打包了 **3 段视频 + 6 张图片**（`res/raw/`），首次启动后在后台解到应用私有目录，
选择主题里显示为「内置 · 滩涂落日 / 云海雪山 / 翠影小鸟」和「内置 · 橙光 1~6」。
装完就有默认可选，不需要电视上有素材、也不需要存储权限。

主题页默认扫描电视的 `Movies`、`Pictures`、`DCIM` 和 `Download` 等常用目录。
可用遥控器打开「选择文件夹」，进入目标目录后选「使用此文件夹」。应用记住所选位置，
显示该文件夹直接包含的图片和视频，以及内置主题。通过「恢复自动扫描」可切回默认目录。

## 守护什么时候会失效

系统冻结进程或升级 APK 后，守护可能处于已启用但未绑定的状态。若主页键落到 TCL 桌面，先用 `adb shell dumpsys accessibility` 查看守护是否启用和绑定，再重启电视验证。支持固件「开机进入」的电视仍可由固件直接启动 Primelis。

首页右下角「守护状态」可随时确认当前状态。

## 已知限制

- 开机到进入 Primelis 约 4 秒（其中约 2.5 秒是系统投递开机广播的耗时，应用无法优化）
- 开机瞬间 TCL 桌面会闪 1~3 次，守护会抢回来，最终停在 Primelis
- 选择主题页首次打开需要 1~2 秒（缩略图异步生成）


## 从源码构建

仓库带完整源码（`app/`），不依赖 Gradle，用 Android SDK 命令行直接编：

```powershell
cd app
.\build2.ps1              # 输出 out\Primelis-TV.apk
```

需要 JDK 17 + Android SDK（build-tools + platforms）。脚本会自动找 `$env:ANDROID_HOME`
或 `D:\charles\program\ai\util\.tools\sdk`，也可以用 `-SdkRoot` 指定。

首次构建会自动生成签名用的 `keystore.jks`（不入库）。

### 目录

| 路径 | 内容 |
| :--- | :--- |
| `app/src/app/tvkit/modeswitch/` | 全部 Java 源码 |
| `app/res/raw/` | 内置主题素材（3 段视频 + 6 张图，打包进 APK） |
| `app/res/drawable/` | 图标与 banner（`tools/make_icon.py` 生成） |
| `app/AndroidManifest.xml` | 权限、四大组件、无障碍服务声明 |
| `app/build2.ps1` | aapt2 → javac → d8 → 签名 的完整流水线 |
| `apk/` | 已构建好的安装包 |

### 关键实现说明

- **开机第一屏**：`BootReceiver` 收 `BOOT_COMPLETED`/`LOCKED_BOOT_COMPLETED` 拉起 `MainActivity`；
  TCL 只给白名单应用投递开机广播，所以需要在「安全卫士 → 权限管理 → 应用自动启动」里打开自启动
- **主页键接管**：`BootGuardService`（无障碍，250ms 轮询前台）+ `GuardForegroundService`（前台服务保活）双通道
- **待机规避**（TCL MT5879 固件 bug，Aerial issue #371）：无障碍守护启用时电视唤不醒。
  收到电源键、或 `ACTION_SCREEN_OFF` 时立刻把自己从 `enabled_accessibility_services` 摘掉，
  `ACTION_SCREEN_ON` 时再加回并重新绑定
- **选择主题**：`PickerActivity` 扫描默认目录或选定的文件夹，并显示内置素材

## 许可

MIT，见 [LICENSE](LICENSE)。
