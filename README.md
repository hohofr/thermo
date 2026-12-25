# Thermo DZ — Android source project

Arabic-first Android app for reading engine coolant temperature from a paired ELM327 Bluetooth Classic OBD-II adapter.

## Features in this first build
- Lists already-paired Bluetooth devices and lets the user select ELM327.
- Opens the standard Bluetooth SPP serial connection.
- Initializes the ELM327 and polls OBD-II PID `0105` (coolant temperature).
- Converts response byte A using `A - 40 °C`.
- Shows live temperature, session maximum, and an adjustable audible alarm threshold.

## Requirements
- Android Studio with Android SDK 35 and JDK 17.
- ELM327 Bluetooth Classic adapter paired in Android Bluetooth settings (PIN is commonly 1234 or 0000; check adapter documentation).
- Vehicle/ECU must support PID 0105. Some low-cost or BLE-only adapters need a different connection implementation.

## Build
Open this folder in Android Studio, allow Gradle sync, then Build > Build Bundle(s) / APK(s) > Build APK(s).

## Important limitations of this prototype
- This is source code, not a compiled/signed APK.
- First version reads coolant temperature only; oil temperature is not universally available through a standard PID.
- Alarm threshold is user-adjustable; it is not a substitute for the vehicle manufacturer's warning limits.
- Connection uses Bluetooth Classic SPP; BLE-only ELM327 adapters are not supported in this first version.
