# TCL MT5879 开机与待机

## 开机第一屏

旧版真机上，`TclBootAppPolicy` 读到了 `bootMode = 4` 和 `cmpName = app.tvkit.modeswitch/.MainActivity`，紧接着记录 `Boot app can not find`，系统随即启动 `com.tcl.cyberui/.MainActivity`。旧版 Activity 在 Direct Boot 查询下也返回 `No activity found`。v1.9 把 `MainActivity` 声明为 `directBootAware`。用户存储尚未解锁时可先显示 Primelis 启动画面，解锁后再读原有主题和设置，避免凭据存储异常。首页在本次开机进入过前台后，后续开机广播会跳过拉起。

1. 用多屏互动覆盖安装当前版本，升级时保留原签名。确认安全卫士里「自启动」「关联启动」都允许。安装后按以下步骤重启。
2. 先记下 `system` 下的两个原值。电视具有 `com.tcl.ttvs`，或设置已经存在时，可尝试固件的「开机进入」。

   ```sh
   adb shell pm path com.tcl.ttvs
   adb shell settings get system boot_app_mode
   adb shell settings get system boot_app_componentname
   adb shell settings put system boot_app_mode boot_launcher
   adb shell settings put system boot_app_componentname app.tvkit.modeswitch/.MainActivity
   adb shell cmd package resolve-activity --brief --query-flags 524288 -n app.tvkit.modeswitch/.MainActivity
   adb reboot
   ```

3. 重连后对照日志。Direct Boot 查询应返回 Primelis 组件。固件应先发起 Primelis 的 `START`，开机至首屏阶段应没有 TCL 桌面的 `wm_set_resumed_activity` 或 `Displayed`。要确认一帧都没有露出，用手机录下开机动画结束到 Primelis 首页完整显示的过程。

   ```sh
   adb logcat -d -s TclBootAppPolicy ActivityTaskManager PrimelisBoot
   adb logcat -d -b events -s wm_set_resumed_activity wm_on_resume_called wm_activity_launch_time
   adb shell dumpsys window
   ```

2026-11-29 实测，TCL 国行 MT5879（固件构建 `2026100921`）覆盖安装 v1.9 后重启。固件以 UID `1000` 启动 Primelis。`MainActivity` 在用户解锁前已进入前台，比 `LOCKED_BOOT_COMPLETED` 早约 1.4 秒。开机事件只记录到 Primelis 进入前台，两个开机广播均跳过了重复拉起。解锁后的界面树包含两张首页卡片和底部的四个入口。

按照系统日志的开机时钟，固件在约 14 秒发起 Primelis 启动，在约 15 秒请求结束系统开机画面。v1.9.1 真机重启时，两张首页卡片在解锁前绘制，比 `sf_stop_bootanim` 早约 0.3 秒；约 2.4 秒后应用了个人设置。可用 `adb logcat -d -s PrimelisBoot` 查看 `home layout first draw; userUnlocked=false` 和 `home settings ready`，用 `adb logcat -d -b events -s boot_progress_enable_screen sf_stop_bootanim` 对照固件时间。

`ACTION_USER_STARTED` 是给动态接收器的广播，得先有应用进程。`PRE_BOOT_COMPLETED` 走系统升级后的预启动流程。窗口属性和 `ActivityOptions` 也要等启动请求已发出才起作用。对没有 TCL 固件开机入口的版本，可以接受守护接管前的短暂切换，或使用遥控待机。必须保证冷启动首屏时，应选已实测支持「开机进入」的固件或机型。Aerial 有同平台的设置和实测记录。[Aerial 的 TCL MT5879 文档](https://github.com/pengchujin/aerial-tv/blob/main/docs/devices/tcl-mt5879-cn.md#开机自启tcl-的自启动管理)

## 遥控待机与唤醒

旧版日志中，首次按电源时 TCL 收到 `wakeup_pkg:system_server` 并记录 `interceptStrWakeup ret = true`，之后收到 `wakeup_pkg:NotInjected` 才放行。v1.9 的无障碍服务只监视窗口。收到 `SCREEN_OFF` 后前台服务暂停接管，有恢复权限时通过 `disableSelf()` 退出无障碍。连续亮屏 8 秒后，只恢复本次待机退出的 Primelis 服务。`ACCESSIBILITY_ENABLED` 由系统管理。Aerial 的报告也观察到相同的 TCL 唤醒拦截。[Aerial #1316](https://github.com/pengchujin/aerial-tv/issues/1316)

1. 运行 `adb shell dumpsys accessibility` 确认开机守护已绑定。若安全卫士已放行且服务仍未启用，把 `app.tvkit.modeswitch/.BootGuardService` 追加到现有 `enabled_accessibility_services` 项末尾，原样保留 TCL 的 `com.tcl.walleve` 等条目。待机恢复需要 `adb shell pm grant app.tvkit.modeswitch android.permission.WRITE_SECURE_SETTINGS`。后台拉起需要 `adb shell appops set app.tvkit.modeswitch SYSTEM_ALERT_WINDOW allow`。用 `adb shell appops set app.tvkit.modeswitch GET_USAGE_STATS allow` 启用亮屏后的前台应用检测。如果授予后马上重启，先运行 `adb shell cmd appops write-settings` 将 AppOps 的待写入变更持久化。
2. 用物理遥控器按电源进入待机，等待约 60 秒，再按一次。确认屏幕亮起。重复至少三次，包含一次较长待机。待机时网络 ADB 可能断开，醒后再重连。`adb shell input keyevent` 的唤醒来源和物理遥控器不同。

   ```sh
   adb logcat -d -s PrimelisGuard PowerManagerService TclPowerManagerService
   adb shell settings get secure enabled_accessibility_services
   adb shell dumpsys accessibility
   ```

   预期看到 `screen off; takeover paused` 和 `standby: requested accessibility disableSelf`。第一次唤醒应放行。v1.9.1 在收到亮屏广播后立即检查前台，授予 `GET_USAGE_STATS` 时若检测到 TCL 桌面，应看到 `requesting home: wake: usage stats saw TCL Home`。约 8 秒后才应看到 `wake: restored Primelis to enabled services` 和重新绑定时的 `accessibility connected; window monitoring only`。重新绑定后服务列表仍应包含升级前的系统服务。若首次唤醒仍被拦截，可在完全亮屏且守护恢复后只移除 Primelis 的条目，再做同样的物理遥控对照。

2026-11-29 真机短待机验证，电视约 18 秒后收到一次物理电源唤醒。TCL 记录 `wakeup_pkg:NotInjected`、`interceptStrWakeup ret = false`。亮屏约 8 秒后守护重新绑定，前台回到 Primelis，三个 `com.tcl.walleve` 服务均保留。

同日，v1.9.1 真机短待机复测，从物理电源唤醒到 Primelis 回前台约 1.6 秒，TCL 桌面在前台约 1.2 秒。Primelis 的无障碍服务在亮屏约 8 秒后重新绑定。

真机日志显示，TCL 在待机唤醒时走的是 `startStrApp: boot_launcher,forceStartHome`，由系统在发出 `SCREEN_ON` 之前启动 `com.tcl.cyberui`。v1.9.2 在这台 Android 11 MT5879 上增加了一个视觉过渡。从 Primelis 首页进入待机时，应用把当前首页静帧放到浮窗，唤醒后由恢复焦点的首页接手。浮窗只在 Primelis 是固件的开机目标且拥有悬浮窗权限时启用，亮屏后超时也会撤掉。切换到其他应用后待机，沿用正常的唤醒流程。

测试时先停在 Primelis 首页，再用遥控器待机并唤醒。日志中应在待机后看到 `standby cover attached`，唤醒时仍会出现 TCL 桌面的系统启动事件，Primelis 恢复焦点后应看到 `standby cover removed`。可用外部录像核对屏幕是否直接从启动画面过渡至 Primelis。

v1.9.2 真机短待机日志中，静帧在亮屏前约 3.1 秒挂上，在 Primelis 恢复前台后撤掉。一次电源键正常唤醒。另一次重启的首个前台仍是 Primelis。

2026-11-30，v1.9.4 改用首页的生命周期判断熄屏时是否该显示静帧。雷鸟 MT5879 上用物理遥控器待机并唤醒，日志确认静帧在熄屏时挂上，首页恢复焦点后撤掉，守护服务随后重新绑定。完整重启时，Primelis 首页比系统请求结束开机动画早约 0.25 秒绘制，前台记录中没有 TCL 桌面。

同一台电视上，在 Primelis 首页按返回会留在首页，从 SwiftTV 选择「退出到桌面」会直接返回 Primelis。两条路径均通过前台切换日志复测。

## 恢复原开机目标

把 `boot_app_mode` 和 `boot_app_componentname` 分别写回第二步记录的原值。原值显示为 `null` 的项用 `adb shell settings delete system <设置名>` 删除。需要完全停用 Primelis 的主页接管时，在亮屏且守护恢复后只移除它自己的无障碍服务条目，并撤销用量统计兜底（若已启用）。
