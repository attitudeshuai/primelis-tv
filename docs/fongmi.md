# FongMi 影视电视版

用 FongMi 点播电影和剧集，用 SwiftTV 看央视和卫视直播。FongMi 支持遥控器操作、跨站搜索、观看记录、字幕和倍速，也能播放本地文件。在线点播需要单独配置你有权使用的片源。[FongMi 项目主页](https://github.com/FongMi/TV)

## 雷鸟电视安装

1. 雷鸟 MT5879 的 Android 11 固件只支持 32 位应用，选择官方电视版 **5.9.0** 的 `leanback-armeabi_v7a.apk`。[官方下载](https://github.com/FongMi/Release/releases/download/5.9.0/leanback-armeabi_v7a.apk)
2. 如果电视拒绝 ADB 安装，可以用 TCL「多屏互动」推送 APK，在电视上确认。这台雷鸟使用该方式完成安装。
3. 在 **Primelis → 我的应用 → 添加应用** 里选「影视」。以后从「我的应用」打开「影视」即可。

## 点播配置

打开 **影视 → 设置 → 点播**，输入一条配置地址并确认。回到首页后选择站点，再浏览或搜索影片。

| 配置 | 建议 | 地址 |
| :--- | :--- | :--- |
| 菜妮丝 | 首选。可以先试「光影」站点。 | [`https://tv.xn--yhqu5zs87a.top/`](https://tv.xn--yhqu5zs87a.top/) |
| 王二小 | 备用。部分标注 4K 的网盘线路需要登录对应网盘。 | [`https://9280.kstore.vip/newwex.json`](https://9280.kstore.vip/newwex.json) |

2026-11-30 在雷鸟 MT5879 上验证了「菜妮丝 → 光影」能加载列表并起播《无上神帝》第 1 集，也验证了 Primelis 的「影视」入口。两条配置及其依赖文件当时均可下载，依赖校验值匹配。「王二小」的具体片目尚未在电视上试播。实际可播内容和清晰度取决于站点和网络。[TVAPP 接口源清单](https://github.com/youhunwl/TVAPP#接口源-)
