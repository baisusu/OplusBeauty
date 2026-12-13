# OplusBeauty

ColorOS 16 的桌面美化 LSPosed 模块。侧滑返回箭头换成粉色猫爪，状态栏流体云胶囊与摄像头挖孔加一圈 SDF 辉光 + 粒子，锁屏与屏下指纹圈套同一套特效圈，颜色随电池状态自动切换。

> 只在 **一加 Ace 6T（PLR110 / ColorOS 16 / Android 16 / API 36）** 上真机验证过。ColorOS 版本不同，类名和 hook 点大概率对不上，需要自己改。

## 功能

- **侧滑返回猫爪**：替换 `SideGestureNavView` 的返回图标位图，跟随手势跟手显示。
- **状态栏光环**：胶囊态沿胶囊轮廓、默认态沿挖孔圆周绘制贴边辉光，带呼吸与沿轮廓爬行的粒子。
- **同款指纹圈**：锁屏 / 屏下指纹按压圈套用同一套掩膜渲染，颜色规则一致。
- **按状态取色**：充电、低电量（≤20%）、省电模式各一个颜色，优先级 充电 > 省电 > 低电量 > 默认。
- **可视化设置页**：开关、光带宽度、孔环大小、呼吸速度、粒子速度、粒子闪烁、四路取色全部可调，改完即时生效（广播推到 SystemUI，不用重启）。

## 实现要点

环体不是"描边叠几层"，而是把 stadium SDF 逐像素预生成一张白色 ARGB 掩膜位图：内侧线性 ramp、外侧 `(1 - d/spread)^2.2`。每帧只改 paint 的 alpha 做呼吸，颜色用 `PorterDuffColorFilter(color, SRC_IN)` 调制，换色不重建位图。掩膜用多槽 LRU 缓存，避免孔环 60fps 与指纹圈 15fps 交替绘制时反复重算导致掉帧。

## 环境要求

- Windows + PowerShell 7
- JDK 17（`JAVA_HOME`）
- Android SDK：build-tools 36.0.0、platform android-36（`ANDROID_SDK_ROOT`）
- `libs/api-82.jar` 是 Xposed API 存根，已随仓库提供

## 构建

```powershell
pwsh -File build.ps1
# 或显式指定路径
pwsh -File build.ps1 -SdkRoot D:\Android\Sdk -JdkHome D:\jdk-17
```

产物在 `build\OplusBeauty.apk`。首次构建会自动生成 `debug.keystore`（口令 android），只为本地安装，不要拿去上架。

安装：

```
adb install -r build\OplusBeauty.apk
```

装完在 LSPosed 里启用模块、作用域勾 `com.android.systemui`，然后重启 SystemUI 或重启手机。

## 设置项

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `side_paw` | true | 侧滑返回猫爪 |
| `glow_on` | true | 光环总开关 |
| `particles` | true | 轮廓粒子 |
| `spread_dp` | 9 | 光带宽度（dp） |
| `hole_scale` | 115 | 孔环大小（%） |
| `fp_ring` | true | 指纹圈特效 |
| `breath_pct` | 100 | 呼吸速度（40–250%） |
| `part_speed_pct` | 100 | 粒子速度（0–300%） |
| `part_flicker_pct` | 100 | 粒子闪烁（0–300%） |
| `color_auto` | true | 跟随状态自动变色 |
| `color_normal` | `0xFFFF3B5C` | 默认状态颜色 |
| `color_charging` | `0xFF39FF8E` | 充电中 |
| `color_low` | `0xFFFFD24A` | 低电量（≤20%） |
| `color_save` | `0xFF4A7BFF` | 省电模式 |

设置值存在模块自身 SharedPreferences（LSPosed 会重定向），改完通过 `com.baisu.oplusbeauty.SYNC` 广播推给 SystemUI 内存快照，所以不需要重启。

## 自助开关

排查问题时可以在设备上放两个哨兵文件，模块检测到就跳过对应 hook：

- `/data/local/tmp/oplusbeauty_off`：完全不 hook
- `/data/local/tmp/oplusbeauty_nohole`：不画状态栏光环

## 免责

改 SystemUI 有把手机改到开不了机的风险，自己负责。作者只在自己的机器上验证过这一个 ROM 版本。