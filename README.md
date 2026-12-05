# Growatt BLE Tools for Android

<p align="center">
  <img src="images/app-icon.png" width="160" alt="Growatt BLE Tools app icon">
</p>

[![Latest release](https://img.shields.io/github/v/release/nixo2/growatt-ble-tools-android)](https://github.com/nixo2/growatt-ble-tools-android/releases/latest) [![Downloads](https://img.shields.io/github/downloads/nixo2/growatt-ble-tools-android/total)](https://github.com/nixo2/growatt-ble-tools-android/releases) [![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE) ![Android](https://img.shields.io/badge/Android-12%2B-green) ![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-purple) ![BLE](https://img.shields.io/badge/Bluetooth-Low%20Energy-blue)

**Local monitoring, configuration and diagnostics for Growatt NOAH 2000 and NEXA 2000 battery storage systems via Bluetooth Low Energy (BLE).**

Growatt BLE Tools is an independent, native Android application that communicates directly with your battery storage system. No Growatt account, cloud service or internet connection is required for BLE device communication.

The application is designed for everyday monitoring as well as advanced troubleshooting and register-level diagnostics.

## Features

| Area | Functionality |
| --- | --- |
| Device management | BLE discovery, automatic model detection, saved devices, custom names, JSON import and export |
| Dashboard | Model-specific dashboards with state of charge, power flow, battery temperatures, PV yield, operating mode, battery health and connection status |
| Operating parameters | Battery charge/discharge limits, output power and additional NEXA-specific operating settings |
| Timeslots | View, edit and delete all nine timeslots; on-demand bulk loading and caching |
| Connectivity | Read and configure Wi-Fi and MQTT settings; restart the datalogger |
| Smart meters | Discover, pair and unpair supported meters; inspect connected devices and meter readings |
| Register overview | Decoded register values, raw values, individual block refresh and copyable output |
| Direct register access | Read I, H and C registers; write H and C registers with read-back verification |
| Diagnostics | BLE connection logs, protocol diagnostics and copyable diagnostic output |
| Credentials | Manual entry or INI import, optional encrypted local storage |

## Model-specific functionality

Both models share the core BLE tools, including timeslot management, connectivity configuration, smart meter management and direct register access. Dedicated device profiles provide model-specific register interpretation and dashboards.

| Function | NOAH 2000 | NEXA 2000 |
| --- | --- | --- |
| PV input monitoring | PV1–PV2 | PV1–PV4 |
| Battery monitoring | SOC, temperatures, cell voltage range and heating status | SOC, temperatures, cell voltage range, battery voltage and current |
| Power monitoring | PV, output and charging power | PV, AC and charging power, grid and off-grid measurements |
| Energy counters | 32-bit energy counters | 32-bit energy counters and additional daily energy values |
| Battery limits | Charge and discharge limits | Charge and discharge limits |
| Default output power | Supported | Supported, with Power+ setting |
| Grid charging | — | Configurable |
| Export limitation | — | Anti-backflow control and configurable export limit |
| Operating readiness | — | Always-on and AC always-on settings |
| Off-grid AC outlet | — | Enable/disable and monitor actual outlet status |

### NEXA operating parameters

The dedicated operating parameters screen groups battery limits, power control, export limitation and operating readiness. It supports the following NEXA-specific settings:

- **Always on (H304):** Keep the device awake, subject to battery protection and firmware behavior.
- **AC always on (H305):** Control automatic AC shutdown under low-load conditions.
- **Default output power (H322):** Configure the default output power.
- **Anti-backflow and export limit (H323/H324):** Configure export control and its percentage limit together; a suitable smart meter is required for meter-based control.
- **Power+ (H325):** Select the extended output power range (up to 1000 W instead of 800 W, subject to device and firmware limits).
- **Grid charging (H326):** Enable or disable charging from the AC grid.
- **Off-grid mode (H327):** Control the off-grid AC outlet. Its actual status (I18) is displayed separately from the configured setting.

Changes are sent directly over BLE and followed by read-back verification. A successful register write does not establish that a particular physical power level has been achieved. Observe local regulations and device specifications when changing output or export settings.

## Screenshots

The existing screenshots illustrate the core interface; the NEXA dashboard and operating parameters screen provide additional model-specific information and controls.

<p align="center">
  <img src="screenshots/dashboard.png" width="30%" alt="Dashboard">
  <img src="screenshots/dashboard2.png" width="30%" alt="Dashboard">
  <img src="screenshots/dashboard3.png" width="30%" alt="Dashboard">
</p>

<p align="center">
  <img src="screenshots/timeslots.png" width="30%" alt="Timeslots">
  <img src="screenshots/limits.png" width="30%" alt="Operating Parameters">
  <img src="screenshots/params.png" width="30%" alt="Operating Parameters">
</p>

<p align="center">
  <img src="screenshots/configuration.png" width="30%" alt="Configuration">
  <img src="screenshots/devices.png" width="30%" alt="Smart Meter Management">
  <img src="screenshots/registers.png" width="30%" alt="Register Overview">
</p>

## Device compatibility

| Device | Support status |
| --- | --- |
| Growatt NOAH 2000 | Supported |
| Growatt NEXA 2000 | Supported — dedicated model profile, dashboard and extended operating parameters |
| Other Growatt devices | Not tested |

The app identifies the device model using the product code (C13) and remembers it in the saved device list. NOAH and NEXA use separate register definitions. Unknown models are not automatically treated as NOAH or NEXA. Both supported models have been tested on physical devices, but not every setting, firmware variant or operating scenario has been independently verified.

Compatibility with every NOAH or NEXA firmware version and Android device has not yet been established.

## Download and installation

Download the signed release APK from the [latest GitHub release](https://github.com/nixo2/growatt-ble-tools-android/releases/latest).

Requirements:

- Android 12 (API 31) or later
- Bluetooth Low Energy support
- Bluetooth enabled and Nearby devices permissions granted
- A supported Growatt NOAH or NEXA within BLE range

Open the downloaded APK and allow installation from the selected source if Android requests it. Only install APKs from a trusted source. Subsequent official APKs signed with the same key can update the existing installation.

## Getting started

1. Open the app and grant the requested Bluetooth permissions.
2. Scan for nearby Growatt devices or import an existing device list.
3. Select a device. The app establishes a BLE connection, authenticates, identifies the model if not already known and reads the initial device data using the appropriate profile.
4. Use the dashboard and navigation menu to access operating parameters, configuration, timeslots, smart meter management, registers and diagnostics.
5. Use Reload to refresh the relevant data when needed.

Device data is cached during use to avoid unnecessary BLE connections when switching between views.

## BLE connection management

The dashboard provides three refresh modes:

- **Off:** Manual refresh only; BLE is released after the operation.
- **10 seconds:** Periodic refresh using temporary BLE connections. The waiting interval starts after the previous cycle finishes.
- **10 seconds + persistent BLE connection:** Periodic refresh while maintaining the BLE connection.

Temporary connections are particularly useful when other applications, such as a BLE watchdog, also need access to the device. They reduce connection occupancy but cannot guarantee conflict-free concurrent access. Avoid simultaneous operations on the same battery system from multiple BLE clients.

Timeslot data is loaded on demand: the initial device read includes the first slot; switching to another slot loads all nine slots in one BLE session using three Modbus read requests. Cached slots can then be viewed without reconnecting.

## Device configuration

Configuration operations are performed directly over BLE. Supported functions include Wi-Fi and MQTT settings, model-specific operating parameters, timeslots, datalogger restart and smart meter management.

Wi-Fi and MQTT credentials can be entered manually or imported from an INI file compatible with the companion Python tools:

```ini
[WIFI]
ssid = MyWiFi
password = MyWiFiPassword

[MQTT]
host = 192.168.2.100
port = 7006
```

Use your own values. Imported credentials are not automatically transferred to a device. Saving credentials locally is separate from applying device configuration.

## Advanced register access

The direct register access interface is available from the register screen.

| Register type | Read | Write |
| --- | --- | --- |
| Input (I) | Modbus FC04 | — |
| Holding (H) | Modbus FC03 | Modbus FC16 |
| Configuration (C) | Growatt query | Growatt set |

Register addresses and numeric values can be entered in decimal or hexadecimal notation. Configuration values support UTF-8 text and raw hexadecimal bytes. Writes require confirmation and are followed by a read-back attempt. Cached device data is invalidated after direct writes to avoid presenting outdated values.

> [!WARNING]
> Direct register access is intended for experienced users. Incorrect or undocumented register writes may disrupt device operation or configuration. Verify addresses, values and device compatibility before writing. A successful read-back confirms the returned value, not necessarily the intended physical behavior of the device. Some action registers may not retain written values.

The bundled device-specific definitions (`registers_noah.txt`, `register_info_noah.txt`, `registers_nexa.txt` and `register_info_nexa.txt`) are part of the application and are used by its register interpretation logic. Suggestions for corrections or additional registers are welcome via GitHub Issues.

## Privacy and security

- Device communication takes place locally via BLE, without a Growatt account or cloud dependency in the app.
- Saved device lists are stored locally.
- Optional persistent credential storage uses AES-GCM encryption with a key managed by Android Keystore.
- Credentials can also be used for the current session without saving them permanently.
- Configuration protocol payloads are redacted from BLE diagnostic logs.

Review exported device lists, diagnostic logs, register output and screenshots before sharing them. They may contain serial numbers, MAC addresses, local network information or other device-specific data. Credential import files contain plaintext secrets and should be protected accordingly.

## Building from source

The project uses Kotlin, Jetpack Compose, native Android BLE APIs and Gradle Kotlin DSL.

```bash
git clone https://github.com/nixo2/growatt-ble-tools-android.git
```

Copy `secrets.properties.example` to `secrets.properties` in the project root and supply the three protocol constants (AES key, AES IV and default handshake key). The AES key and IV must each be 16 bytes in UTF-8. These values are not provided in the source repository. Gradle requires them for local builds and embeds them in the APK. Official APKs already contain the defaults; users do not need to enter anything. This separation is not protection against APK reverse engineering. Never commit `secrets.properties`.

Open the cloned project in Android Studio, allow Gradle synchronization and install any required Android SDK components. Connect an Android device with USB debugging enabled and select the `debug` build variant to run the application.

### Debug and release builds

| | Debug | Release |
| --- | --- | --- |
| App name | Growatt BLE Tools DEV | Growatt BLE Tools |
| Application ID | `io.github.nixo2.growattbletools.debug` | `io.github.nixo2.growattbletools` |
| Signing | Android debug key | Release signing key |
| App data | Separate | Separate |

Both variants can be installed simultaneously. Release builds use conservative R8 code shrinking and resource shrinking, with code optimization and name obfuscation disabled for stability.

To build a debug APK on Windows:

```powershell
.\gradlew.bat assembleDebug
```

For a signed release APK, use Android Studio's **Generate Signed Bundle / APK** workflow with your own signing key. The official release signing key is not part of the repository. APKs signed with a different key cannot update an existing official installation with the same application ID.

## Known limitations

- BLE availability depends on signal quality, Android Bluetooth behavior and other connected clients.
- Some register meanings are based on reverse engineering and may differ between firmware versions.
- Not every smart meter model or pairing scenario has been independently tested.
- The application is intended for local, interactive use rather than unattended background monitoring.

## Roadmap

- Further validation of NEXA-specific registers and operating behavior
- Broader firmware and smart meter compatibility testing
- Further improvements based on community feedback

Roadmap items are planned or proposed, not guaranteed release commitments.

## Related projects and acknowledgements

- [growatt_noah_ble by meiser79](https://github.com/meiser79) — important foundations for the Growatt BLE protocol implementation. Many thanks for the original work and for making it available to the community.

- [longsleep](https://github.com/longsleep) — the Heliobind and Heliobridge projects are additional sources of inspiration for local Growatt integration and the continued development of NEXA support. Many thanks for sharing this work with the community.

## Feedback and contributions

Bug reports, register findings, compatibility reports and feature suggestions are welcome through [GitHub Issues](https://github.com/nixo2/growatt-ble-tools-android/issues).

When reporting a problem, please include the app version, Android version, device model, firmware version, steps to reproduce and relevant diagnostic output with sensitive information removed.

## License and disclaimer

This project is distributed under the [Apache License 2.0](LICENSE).

Growatt BLE Tools is an independent community project and is not affiliated with or endorsed by Growatt. Growatt, NOAH and NEXA are used to identify the relevant products. Use the application at your own risk, particularly when modifying device settings or undocumented registers.
