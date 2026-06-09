# FPGA LED Bluetooth Control

Android + FPGA + Web simulator project for controlling an 8-LED WS2812 strip over Bluetooth serial.

## Contents

- `android/SimpleBluetoothLeTerminal` - Android app with BLE serial control, light modes, sensor pages, posture pixels, and touch LED control.
- `fpga` - Quartus project and Verilog RTL for UART command parsing, parameter registers, RGB effects, and WS2812 output.
- `led_simulator.html` - Browser-based FPGA protocol and LED visual simulator.
- Chinese design notes and course documents are kept in the repository root.

## Protocol

The current pixel protocol is:

```text
AA 12 R0 G0 B0 ... R7 G7 B7 55
```

The FPGA only receives the final 24-bit RGB pixels and displays them in external pixel mode (`mode=19`). Color calculation for posture and touch effects is done on the phone side.

For future feature work, see [FEATURE_EXTENSION.md](FEATURE_EXTENSION.md). New effects should prefer sending final 24-bit RGB pixels with `AA 12` instead of adding FPGA-side color computation.

## Build

Android:

```powershell
cd android/SimpleBluetoothLeTerminal
.\gradlew.bat assembleDebug
```

FPGA:

Open `fpga/fpga.qpf` in Quartus, or run the Quartus compile flow from the `fpga` directory.

## Notes

Generated build outputs, local SDK paths, Quartus databases, captured Bluetooth binary logs, and APK files are intentionally not committed.
