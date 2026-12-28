# OPD2413 状态栏监视器修复（功率 / GPU）

> **来源声明**：本项目是第三方配套补丁，适配对象为 [a709560839/StatusBarMonitor](https://github.com/a709560839/StatusBarMonitor)（「MIUI状态栏监视器 StatusBarMonitor」，作者 **jj**，酷安原帖 [71718136](https://www.coolapk.com/feed/71718136)），原项目以 **GPLv3** 发布。本仓库**不包含原项目的任何代码或 APK**，只是通过 LSPosed hook 调用其类与方法完成适配；原应用请从作者官方渠道获取。本项目同样以 GPLv3 发布。

为一加平板 2 Pro（**OPD2413**）上运行的状态栏监视器 `com.jj.statusbarmonitor` 1.1.0 补上两个在这台机器上取不到的读数：**电池净功率**和 **GPU 占用率 / 频率**。

不重写原应用，不改它的签名和设置：一个 LSPosed 补丁负责换数据源，一个 KernelSU 模块负责把 GPU 节点读出来，两者通过一个非持久系统属性对接。

| | 修复前 | 修复后 |
| --- | --- | --- |
| GPU 占用 / 频率 | 无有效数据 | 百分比 + 实时 MHz |
| 电池功率 | 数值缩水约 1000 倍 | 毫瓦级准确的净充放电功率 |
| CPU / RAM / ZRAM / 温度 / FPS | 原功能 | 保留 |

![修复前](docs/before.png)
![修复后](docs/after.png)
![GPU 1.1 实机](docs/gpu-1.1.png)

## 适配环境

实测环境（不同版本请先核对，混淆短名可能随版本变化）：

| 项 | 值 |
| --- | --- |
| 机型 | 一加平板 2 Pro，`Build.MODEL = OPD2413` |
| 系统 | ColorOS 16 / `OPD2413_16.0.8.300(CN01)`，Android 16，SM8750P |
| 原应用 | StatusBar Monitor 1.1.0 (`com.jj.statusbarmonitor`，versionCode 10100) |
| Root | KernelSU（模块脚本依赖 `/data/adb/ksu/bin/busybox`） |
| 框架 | LSPosed 2.1.1（Xposed API 82） |
| 可选 | LuckyTool 1.3.4 仅用于参考取数方式，**运行时不依赖它** |

补丁里有 `Build.MODEL` 白名单，非 OPD2413 直接返回，不会误伤其他机器；但反过来说，**换机型不会生效**。

## 需要准备什么

设备侧：

- 一加平板 2 Pro，已 root（KernelSU 或带 busybox 的同类方案），已装 LSPosed
- 原状态栏监视器 1.1.0，保持启用
- 能连 ADB（可选，用于排障核对）

构建侧（只有自己重新编译时才需要）：

- PowerShell 7
- JDK 17（`javac` / `jar` / `keytool`）
- Android SDK：`platforms/android-34` + `build-tools/34.0.0`，设置 `ANDROID_HOME`
- Xposed API 82 的 `api-82.jar`（脚本会自动在 `~/.gradle` 缓存里找，也可用 `XPOSED_API` 指定）
- Git Bash 里的 `bash`（仅构建脚本调用链需要时可省）

## 部署

1. 在 KernelSU 管理器里安装 `OPD2413-GPU-1.1.zip`（GPU 采集模块）。
2. 安装 `OPD2413-SBM-Fix-1.1.apk`（LSPosed 补丁）。
3. 打开 LSPosed 管理器 → 启用「OPD2413 状态栏修复」→ 作用域**只勾「系统界面」**。
4. 重启设备（或只重启 SystemUI）。
5. 亮屏等 4 秒左右，状态栏应出现 `3% 222MHz` 这类文字，功率出现 `-2.27W` 这类读数。

两个安装包在 [Releases](../../releases) 里。

### 为什么必须两个都装

SystemUI 进程没有权限直接读 `/sys/class/kgsl/kgsl-3d0/*`，原应用采集进程被系统冻结时也拿不到值；KernelSU 模块以 root 每秒采样一次，通过 `setprop debug.sbm.gpu "<开机秒数>,<MHz>,<占用率>"` 发布，补丁在 SystemUI 里读这个属性。属性超过 4 秒没更新就显示 `--`，有效的 `0%` 会照常显示。

## 技术说明

### 功率

原应用把 `BatteryManager` 的电流当微安处理，而这台机器返回的是毫安，于是读数缩了约 1000 倍。LuckyTool 走的是 OPPO 私有服务：

```java
ServiceManager.getService("vendor.oplus.hardware.charger.ICharger/default");
vendor.oplus.hardware.charger.ICharger$Stub.asInterface(binder).queryChargeInfo();  // 返回 Properties 字符串
```

从返回值里取 `battery_current_now`（mA）与 `battery_voltage_now`（µV），按原应用「正号 = 净充入」的习惯：

```
P(W) = -(I_mA × U_µV) / 1e9
```

实测 `1767 mA × 4375000 µV = -7.73 W`。USB 接入时电量计仍可能下降，所以符号由电流方向决定，接口不可用时回落到 `BatteryManager`。

### Hook 点

| 方法 | 作用 |
| --- | --- |
| `com.android.systemui.statusbar.phone.fragment.CollapsedStatusBarFragment.onViewCreated(View, Bundle)` | 回调完成后找到 tag 为 `sbm_monitor_view` 的原视图，借它的类加载器 |
| `com.jj.statusbarmonitor.collector.PerformanceCollector.collectBatteryData(PerformanceData)` | 保留温度，重写 `batteryPowerW` 与 `isCharging` |
| 同类的 `collectGpuData(PerformanceData)` | 读带时间戳的 GPU 样本，更新 `gpuFreq` 与 `gpuCoreUsages`，跳过原来的外部 settings 命令 |
| `com.jj.statusbarmonitor.ui.view.MonitorView.updateData(PerformanceData)` | 保留原负载柱，补数字百分比，按字体宽度撑开频率文本 |

GPU 采集模块只做只读采样：亮屏每秒一次，背光为 0 时每 3 秒查一次亮屏状态；不碰 SELinux、不改 GPU 频率和充电节点。1.1 用 `flock` 文件锁替代 PID 判断，避免重启后旧 PID 被别的进程复用导致脚本误判「已在运行」而退出。

## 自己编译

```powershell
cd fix
. ./build.ps1                                        # 产出 build/OPD2413-SBM-Fix.apk
javac --release 8 -cp "build/classes;$android;$api" -d build/test Test.java
java  -cp "build/test;build/classes;$android;$api" local.opd2413.sbmfix.Test   # 13 checks passed
cd ..
Compress-Archive -Path kgsl\* -DestinationPath OPD2413-GPU-1.1.zip   # module.prop / service.sh 需在 zip 根目录
```

构建脚本会在 `fix/build/local.p12` 生成本地签名（口令随机写在 `local.pass`），**不要提交这两个文件**，`.gitignore` 已经排除。自行构建的签名和 Release 里的不同，替换前先卸载旧补丁 APK，再重新勾选作用域。仓库不含第三方 APK 与私钥。

## 排障

```powershell
adb -P <端口> -s <序列号> shell getprop debug.sbm.gpu    # 例：39325,222,3
adb -P <端口> -s <序列号> shell cat /proc/uptime
adb -P <端口> -s <序列号> shell logcat -d -s OPD2413-SBM  # 只在启动后前几次采样打日志
```

- GPU 显示 `--`：确认 KernelSU 里模块是启用状态，亮屏等 4 秒；再看 `debug.sbm.gpu` 是否在刷新。
- 功率显示 `--`：说明 `ICharger` 不可用且 `BatteryManager` 读数越界，检查系统版本是否改了私有服务名。
- 装完没反应：作用域没勾「系统界面」，或 `Build.MODEL` 不是 OPD2413。

## 回退

LSPosed 里停用「OPD2413 状态栏修复」→ KernelSU 里移除「OPD2413 状态栏 GPU 采集」→ 卸载 `local.opd2413.sbmfix` → 重启。原监视器与 LuckyTool 都不用动。

## 限制

- 只显示电池侧净功率，不能反推整机总功耗或充电器输入功率。
- 电池电压按约 4.4 V、12140 mAh 口径上报，双电池机型无条件翻倍会高估，所以只取一次主电压。
- 1.1 已验证 BusyBox ash 启动、重复启动互斥、停止后重启与状态栏显示；**尚未做整机重启的回归验证**。
- 依赖 OPPO 私有服务与高通 KGSL 节点，系统大版本升级后需重新核对。

## 来源与授权

| 项 | 说明 |
| --- | --- |
| 适配对象 | [`a709560839/StatusBarMonitor`](https://github.com/a709560839/StatusBarMonitor)，作者 **jj**，酷安原帖 [71718136](https://www.coolapk.com/feed/71718136) |
| 原项目协议 | GNU GPL v3 |
| 本仓库内容 | 独立编写的 LSPosed 补丁（`fix/`）与 KernelSU 采集模块（`kgsl/`），**不含原项目代码、不含原应用 APK** |
| 本仓库协议 | [GPL-3.0-or-later](LICENSE)，与原项目保持兼容 |
| 截图 | 状态栏界面版权归原作者，仅用于说明修复前后的效果 |

适配方式是运行期 hook，没有复制、修改或再分发原应用的任何代码和二进制；如果你要改的是监视器本身而不是打补丁，建议直接去 fork 原项目。若原作者对本项目有任何异议，联系后立即下架。

## 免责

仅供个人设备自用与学习。改系统界面进程、装 root 模块都有风险，出问题请自行承担，先准备好回退路径。
