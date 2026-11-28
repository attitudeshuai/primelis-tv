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
| 开机第一屏 | TCL 固件限制下用「无障碍守护 + 前台轮询」实现，开机自动进入 |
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

### 方式三：adb（推荐，能顺手把权限配好）

```bash
adb connect <电视IP>:5555
adb install -r apk/Primelis-TV-1.0.apk
```

装完建议补这几条（缺了功能会打折）：

```bash
# 允许后台弹页面（主页键接管需要）
adb shell appops set app.tvkit.modeswitch SYSTEM_ALERT_WINDOW allow
# 允许写系统设置（装新版本后自己把无障碍服务加回来）
adb shell pm grant app.tvkit.modeswitch android.permission.WRITE_SECURE_SETTINGS
# 电池优化白名单
adb shell cmd deviceidle whitelist +app.tvkit.modeswitch
```

然后在电视上：

1. 设置 → 无障碍 → 打开 **开机守护**
2. 电视管家 / 安全卫士 → 自启动 → 允许 **Primelis - TV** 自启动
3. 打开应用，在「我的应用」里把常用 App 加进去

## 关于 TCL 固件

这些限制是实机（TCL MT5879 / Android 11）验证过的：

- `boot_app_componentname` 只认声明 HOME 的桌面应用，普通应用设了也不生效
- 非白名单应用收不到 `BOOT_COMPLETED`，也不允许开机绑定无障碍服务
- 系统会冻结后台进程（`FreezeManager`），所以守护被标 `crashed` 后需要重启才恢复

所以实现是：**开机广播立刻拉起 + 无障碍守护轮询前台（250ms）+ 前台服务保活**，三条腿互相兜底。

## 兼容性

- Android 5.0+（`minSdk 21`），主要面向 Android 9–12 的国产电视
- 已在 TCL MT5879（Android 11）实机跑通
- 直播功能依赖第三方 App **SwiftTV**，本项目不包含它

## 致谢

桌面交互与「无障碍守护」思路参考了开源项目 [Aerial](https://github.com/pengchujin/aerial-tv)（MIT）。

## 许可

MIT，见 [LICENSE](LICENSE)。
