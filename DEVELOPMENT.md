# 开发文档

本文档用于说明本项目的整体架构、通信协议、Android App、网页模拟器、FPGA RTL 的开发方式，以及后续功能扩展的推荐路线。

核心建议：后续新增复杂灯效、传感器玩法、交互控制时，优先在 Android App 或网页端计算每颗 LED 的最终 24bit RGB 颜色，然后直接发送给 FPGA。原因很实际：Java/Kotlin/JavaScript 更容易被 AI 辅助修改、运行、日志调试和快速回归；Verilog 逻辑尤其是组合路径、时序收敛、仿真波形和上板验证成本更高，不适合频繁承载复杂颜色算法。

## 项目目标

本项目实现手机通过蓝牙串口控制 FPGA，FPGA 驱动 8 颗 WS2812 LED，实现本地灯效、传感器灯效、触摸控灯和网页协议模拟。

目标不是把所有效果都塞进 FPGA，而是让 FPGA 成为稳定的实时输出层：

- Android App 负责蓝牙连接、UI、传感器、交互和复杂颜色计算。
- 网页模拟器负责协议验证、视觉预览、蓝牙串口/文件回放调试。
- FPGA 负责 UART 接收、协议解析、参数寄存、基础灯效和 WS2812 精确定时输出。

## 目录结构

```text
fpga-led-bluetooth/
├─ android/SimpleBluetoothLeTerminal/   Android 蓝牙控制 App
├─ fpga/                                Quartus 工程
│  ├─ fpga.qpf / fpga.qsf / fpga.sdc
│  └─ rtl/                              Verilog RTL
├─ led_simulator.html                   网页协议与 LED 模拟器
├─ README.md                            项目入口说明
├─ FEATURE_EXTENSION.md                 功能扩展准则
└─ DEVELOPMENT.md                       本开发文档
```

## 数据流

```text
Android App / Web Serial
        |
        |  BLE UART bytes
        v
CH9143 / 蓝牙串口模块
        |
        |  UART RX
        v
FPGA uart_rx.v
        |
        v
cmd_parser.v
        |
        +--> AA CMD D1 D2 D3 55 参数命令
        |
        +--> AA 12 R0 G0 B0 ... R7 G7 B7 55 真彩像素帧
        v
param_regs.v
        |
        v
rgb_effect_gen.v
        |
        v
ws2812_driver.v
        |
        v
WS2812 LED x8
```

## 通信协议

### 普通命令帧

```text
AA CMD D1 D2 D3 55
```

长度固定 6 字节。

常用命令：

| CMD | 名称 | 作用 |
| --- | --- | --- |
| `01` | `C_MODE` | 切换 FPGA 显示模式 |
| `02` | `C_COLOR` | 修改预设颜色编号 |
| `03` | `C_RGB` | 修改自定义 RGB 参数 |
| `04` | `C_BRIGHT` | 修改亮度 |
| `05` | `C_SPEED` | 修改速度 |
| `06` | `C_DIR` | 修改方向 |
| `07` | `C_PLAY` | 播放/暂停 |
| `08` | `C_CLEAR` | 清屏并进入空模式 |
| `09` | `C_MUSIC` | 音乐强度 |
| `0A` | `C_SENSOR` | 传感器 X/Y 参数 |
| `0B` | `C_SCENE` | 一键场景 |
| `0C` | `C_AUTO` | 自动模式开关 |
| `0D` | `C_RESET` | 恢复默认参数 |

### 24bit 真彩像素帧

```text
AA 12 R0 G0 B0 R1 G1 B1 ... R7 G7 B7 55
```

长度固定 27 字节：

- `AA`：帧头。
- `12`：真彩像素帧命令。
- `R0 G0 B0 ... R7 G7 B7`：链路顺序 LED0..LED7 的最终颜色。
- `55`：帧尾。

这条协议是后续扩展的首选协议。App 或网页端直接输出最终 RGB，FPGA 不再根据 `level 0..255` 计算调色板，也不为每种玩法新增复杂 mode。

### 进入外部像素模式

`AA 12` 只更新 FPGA 内部的 `ext_rgb` 缓存，不会自动切换显示模式。要让实体灯显示这些像素，必须先发送：

```text
AA 01 13 00 00 55
```

其中 `13` 是十六进制，对应十进制 `19`，即 `mode=19` 外部真彩像素显示模式。

这个规则很重要：

- `AA 12`：只更新像素缓存。
- `C_MODE=19`：切换到外部像素显示。
- `C_COLOR` / `C_RGB`：只改颜色参数，不切模式。
- `C_CLEAR`：清空并切回空模式。

## LED 顺序

协议中的 `R0 G0 B0 ... R7 G7 B7` 使用链路顺序 LED0..LED7。

App 预览和实体灯板排布：

```text
上排 左 -> 右：LED5 LED6 LED7 LED8  = 链路索引 4 5 6 7
下排 左 -> 右：LED4 LED3 LED2 LED1  = 链路索引 3 2 1 0
```

新增触摸、姿态、拖尾、水波等效果时，UI 命中和视觉排布必须按这个映射转换成链路索引。

## Android App 开发

主要路径：

```text
android/SimpleBluetoothLeTerminal/app/src/main/java/de/kai_morich/simple_bluetooth_le_terminal/
```

关键文件：

| 文件 | 作用 |
| --- | --- |
| `MainActivity.java` | 主 Activity 和导航入口 |
| `DevicesFragment.java` | 蓝牙设备扫描和连接 |
| `SerialService.java` / `SerialSocket.java` | 蓝牙串口读写 |
| `LightControlFragment.java` | 基础灯效控制页 |
| `SensorFragment.java` | 音乐、姿态、摇一摇、触摸控灯 |
| `LedStripView.java` | 8 颗 LED 预览和触摸命中 |
| `GravitySim.java` | 姿态灯效像素生成 |
| `EffectEngine.java` | 本地基础灯效预览 |

App 侧发送普通命令：

```java
byte[] frame = {
    (byte)0xAA, (byte)cmd,
    (byte)d1, (byte)d2, (byte)d3,
    (byte)0x55
};
service.write(frame);
```

App 侧发送 8 颗 LED 真彩像素：

```java
byte[] f = new byte[27];
f[0] = (byte)0xAA;
f[1] = (byte)0x12;
for (int i = 0; i < 8; i++) {
    int color = colors[i];
    f[2 + i * 3] = (byte)Color.red(color);
    f[3 + i * 3] = (byte)Color.green(color);
    f[4 + i * 3] = (byte)Color.blue(color);
}
f[26] = (byte)0x55;
service.write(f);
```

新增 App 创意玩法推荐流程：

1. 新增入口按钮或页面类型。
2. 在 App 读取输入，例如触摸、麦克风、加速度、陀螺仪、滑条、颜色选择器。
3. 在 Java 中维护 8 颗灯的状态数组。
4. 每帧计算最终 `int[] colors`。
5. 用户点击启用时发送 `C_MODE=19`。
6. 动画过程中限流发送 `AA 12` 像素帧。
7. 关闭或离开页面时发送全黑 `AA 12` 清屏，不额外抢占其他模式。

建议发送频率：

| 场景 | 建议 |
| --- | --- |
| 本地 UI 预览 | 可 60fps |
| 蓝牙像素发送 | 25-30fps |
| 慢速渐变 | 15-25fps |
| 滑条/参数命令 | 做节流，停止拖动时补发最终值 |

不要把每个 UI 渲染帧都无节制发到蓝牙。UI 可以流畅，蓝牙发送要稳。

## 网页模拟器开发

文件：

```text
led_simulator.html
```

网页模拟器用于：

- 使用 Web Serial 接收串口字节流。
- 解析 `AA CMD D1 D2 D3 55`。
- 解析 `AA 12 ... 55` 真彩像素帧。
- 按 FPGA 的寄存器和灯效逻辑模拟 8 颗 LED。
- 回放 `blue.bin` 等蓝牙日志文件。
- 对比 App 发送协议是否符合预期。

新增网页玩法时，也应优先生成 `AA 12` 像素帧。网页可以作为 App 开发前的快速验证环境：先在网页中调出好看的颜色、渐变和衰减，再移植到 Android Java。

网页性能建议：

- Canvas 渲染和串口解析解耦。
- 不要每帧重建 DOM。
- 大光晕、渐变、阴影要控制数量。
- 日志列表做数量限制。
- 串口输入解析要容错，遇到错误帧能重新寻找 `AA` 帧头。

## FPGA RTL 开发

主要路径：

```text
fpga/rtl/
```

关键文件：

| 文件 | 作用 |
| --- | --- |
| `rgb_bluetooth_top.v` | FPGA 顶层，连接蓝牙命令层和 LED 控制层 |
| `bt_cmd_layer.v` | UART 接收、命令解析、参数寄存封装 |
| `uart_rx.v` | UART 接收 |
| `cmd_parser.v` | 解析普通命令帧和 `AA12` 像素帧 |
| `param_regs.v` | 参数寄存器和 `ext_rgb` 缓存 |
| `rgb_ctrl_top.v` | 灯效生成和 WS2812 驱动封装 |
| `rgb_effect_gen.v` | FPGA 本地灯效和 `mode=19` 外部像素显示 |
| `ws2812_driver.v` | WS2812 GRB 单线时序输出 |
| `debug_status.v` | 调试 LED 状态 |

FPGA 适合做的事情：

- UART 字节接收。
- 固定长度协议解析。
- 寄存器保存。
- 简单状态机。
- WS2812 精确定时。
- 少量本地基础灯效。

FPGA 不推荐承担的事情：

- 每颗灯实时除法。
- HSV 到 RGB 的复杂转换。
- 多段调色板插值。
- 浮点近似。
- 大量组合逻辑渐变。
- 为每个 App 创意玩法新增 mode。

原因是 Verilog 的调试闭环更慢：需要综合、时序检查、仿真或上板观察；出问题时可能是协议、状态机、组合路径、寄存器时序、复位、跨模块连接或 WS2812 时序共同导致。相比之下，Java/网页代码可以用日志、断点、UI 预览、AI 辅助重构快速定位问题。

## 为什么优先直接传 24bit RGB

这是项目后续扩展的最重要工程原则。

推荐方案：

```text
传感器/交互/UI 参数
        |
        v
App 或网页计算最终颜色
        |
        v
AA 12 R0 G0 B0 ... R7 G7 B7 55
        |
        v
FPGA mode=19 直接显示
```

好处：

- AI 更擅长辅助调试 Java/JavaScript：可以快速改算法、加日志、写预览、检查数组越界和节流逻辑。
- Android Studio 可以直接运行、断点、看 Logcat。
- 网页可以立即刷新验证视觉效果。
- FPGA 逻辑保持稳定，减少时序风险。
- 协议统一，App、网页、FPGA 三端更容易对齐。
- 不需要为每个新玩法设计新命令和新 mode。
- 颜色算法可以更自由，例如 HSV、渐变、衰减、拖尾、水波、压力映射、音乐频谱、姿态粒子。

不推荐方案：

```text
App 只发 level / 参数
        |
        v
FPGA 每颗灯实时算颜色
        |
        v
WS2812 输出
```

这个方案看起来通信量少，但会把复杂性压到 Verilog。8 颗灯数据量很小，27 字节像素帧在 25-30fps 下蓝牙串口完全可以接受，因此没有必要为了省少量字节牺牲 FPGA 稳定性和调试效率。

## 新功能开发模板

新增一个复杂互动效果时，优先按下面模板做：

1. 确认是否能用 `AA12` 表达。
2. 如果能，就不要新增 FPGA mode。
3. 在 App 或网页维护 `int[8] colors`。
4. UI 预览直接调用 `LedStripView.setColors(colors)`。
5. 启用时发送 `C_MODE=19`。
6. 运行时按 25-30fps 发送 `sendPixels(colors)`。
7. 停止时发送全黑像素帧。
8. 用 `led_simulator.html` 验证协议和颜色顺序。
9. 再上实体 FPGA 验证。

只有以下情况才考虑修改 FPGA：

- LED 数量变化。
- WS2812 时序需要调整。
- UART 波特率或协议底层变化。
- 需要新增非常基础、离线也能运行的本地灯效。
- `mode=19` 外部像素显示路径存在 bug。

## 调试流程

推荐从软件到硬件逐层验证：

1. Android 本地预览是否正确。
2. App 发送帧是否正确，重点检查帧头、命令、长度、帧尾。
3. 用网页模拟器读取串口或导入 `blue.bin`，确认解析结果。
4. 确认启用外部像素前发送了 `AA 01 13 00 00 55`。
5. 确认 `AA12` 的 LED 顺序是否符合实体排布。
6. 再检查 FPGA 串口接收和 `cmd_parser` 状态。
7. 最后检查 WS2812 输出和供电。

常见问题：

| 现象 | 优先检查 |
| --- | --- |
| App 预览正常，实体灯不变 | 是否已发送 `C_MODE=19` |
| 颜色更新了但模式没切换 | 这是正常规则，`AA12` 不切 mode |
| 灯顺序反了 | 检查链路索引和 2x4 排布映射 |
| 触摸松手没有渐暗 | 检查 App 侧动画 tick 和 `sendPixels` 节流 |
| 只有红绿两色 | 检查颜色映射函数是否被压成固定 255 或只有两段 |
| 蓝牙卡顿 | 降低发送帧率，避免每个 UI 帧都发 |
| 网页卡顿 | 减少光晕绘制和 DOM 日志刷新 |
| FPGA 编译时序差 | 避免新增大组合逻辑，把颜色算法放回 App |

## 构建

Android Debug APK：

```powershell
cd android/SimpleBluetoothLeTerminal
.\gradlew.bat assembleDebug
```

Quartus：

```text
使用 Quartus 打开 fpga/fpga.qpf，然后运行编译。
```

也可以使用本机 Quartus 路径：

```powershell
"D:\altera_lite\24.1std\quartus\bin64\quartus.exe"
```

Android Studio：

```powershell
D:\SoftWare\AndroidStudio\bin
```

## 验收标准

每次新增功能后至少确认：

- Android 可以成功 `assembleDebug`。
- App 旧入口仍能打开，音乐、姿态、摇一摇、触摸控灯不互相抢占。
- 新复杂玩法优先使用 `AA12` 发送最终 24bit RGB。
- 未恢复旧 `AA11` level 协议。
- `AA12` 不自动切换 mode。
- 启用真实像素显示前发送 `C_MODE=19`。
- 停止或离开页面时会发送全黑像素帧。
- 网页模拟器能正确解析新帧。
- FPGA Quartus 编译无 RTL 错误。
- 实体灯颜色、顺序、亮灭、渐变和 App 预览一致。

## 后续扩展建议

适合优先在 App/网页侧实现的功能：

- 触摸水波扩散。
- 手指拖尾。
- 麦克风频谱灯。
- 姿态粒子灯。
- 颜色主题编辑器。
- 每颗灯独立亮度曲线。
- 渐变速度、颜色、方式配置。
- 多点触控压力或面积映射。
- 蓝牙帧录制和回放。

这些功能都可以直接输出 8 颗灯最终 RGB，不需要改 FPGA。FPGA 越稳定，App 和网页越自由，整个项目越容易继续扩展。
