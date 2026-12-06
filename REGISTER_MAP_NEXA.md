# Growatt NEXA 2000 – Register Map

## Introduction

This document describes the registers used by Growatt BLE Tools for local monitoring and control of the Growatt NEXA 2000 via BLE. It is a community-maintained implementation reference, not an official manufacturer specification or a complete register map. It reflects the public Android project's register definitions and implementation used for the Release 1.4 layout update. Mappings implemented in the app are not necessarily independently verified on every firmware version.

## 1. Register types

All addresses are decimal unless explicitly marked hexadecimal. I and H registers contain 16-bit words. C identifiers belong to the Growatt configuration protocol, not standard Modbus.

| Prefix | Type | Read | Write |
|---|---|---|---|
| I | Input | FC04 | — |
| H | Holding | FC03 | FC16 (supported registers only) |
| C | Configuration | 0x19 | 0x18 (supported identifiers only) |

Modbus requests are carried by Growatt function 0x17. Register addresses are used directly, without adding a 30001 or 40001 offset.

## 2. Input registers (I)

| Register | Description | Conversion / format | Unit |
|---|---|---|---|
| I2 | Internal faults | 16-bit mask | — |
| I3 | Grid faults | 16-bit mask | — |
| I4 | Output faults | 16-bit mask | — |
| I5 | AC power | 30000 − raw | W |
| I6 | Smart meter connected | 0 = No; 1 = Yes | — |
| I7 | Total PV power | Raw | W |
| I8 | Operating mode | 0 = Load First; 1 = Battery First; 2 = Smart Self-Use | — |
| I10 | Battery status | 0 = Idle; 1 = Charging; 2 = Discharging | — |
| I11 | Battery charging power | Raw − 30000 | W |
| I12 | Number of stacked batteries | Raw | — |
| I13 | Total SOC | Raw | % |
| I14 | Battery heater status | Bits 0–3 | — |
| I15 | Battery pack protection faults | 16-bit mask | — |
| I18 | Off-grid output status | 0 = Off; 1 = On | — |
| I21–28 | Serial number | ASCII | — |
| I29 | Battery 1 SOC | Raw | % |
| I30 | Battery 1 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I41 | Battery 2 SOC | Raw | % |
| I42 | Battery 2 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I53 | Battery 3 SOC | Raw | % |
| I54 | Battery 3 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I65 | Battery 4 SOC | Raw | % |
| I66 | Battery 4 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I71–72 | Daily PV energy | UINT32 × 0.1 | kWh |
| I73–74 | Monthly PV energy | UINT32 × 0.1 | kWh |
| I75–76 | Yearly PV energy | UINT32 × 0.1 | kWh |
| I77–78 | Output energy | UINT32 × 0.1 | kWh |
| I79 | Daily battery discharge energy | Raw × 0.1 | kWh |
| I80 | Daily battery charge energy | Raw × 0.1 | kWh |
| I82 | Daily AC output energy | Raw × 0.1 | kWh |
| I90 | Charge limit | Raw | % |
| I91 | Discharge limit | Raw | % |
| I92 | PV1 voltage | Raw × 0.01 | V |
| I93 | PV1 current | Raw × 0.01 | A |
| I94 | PV1 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I95 | PV2 voltage | Raw × 0.01 | V |
| I96 | PV2 current | Raw × 0.01 | A |
| I97 | PV2 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I98 | NEXA device temperature | Raw × 0.1 − 273.1 | °C |
| I99 | Maximum cell voltage | Raw × 0.001 | V |
| I100 | Minimum cell voltage | Raw × 0.001 | V |
| I101 | Battery cycle count | Raw | — |
| I102 | State of health (SOH) | Raw | % |
| I103 | PV3 voltage | Raw × 0.01 | V |
| I104 | PV3 current | Raw × 0.01 | A |
| I105 | PV3 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I106 | PV4 voltage | Raw × 0.01 | V |
| I107 | PV4 current | Raw × 0.01 | A |
| I108 | PV4 temperature | Raw × 0.1 − 273.1; zero = unavailable | °C |
| I109 | Off-grid voltage | Raw × 0.1 | V |
| I110 | Off-grid current | Raw × 0.01 − 300 | A |
| I111 | Off-grid power | Raw × 0.1 − 3000 | W |
| I112 | Battery voltage | Raw × 0.1 | V |
| I113 | Inverter temperature | Raw × 0.1 − 273.1 | °C |
| I114 | Inverter bus voltage | Raw × 0.1 | V |
| I115 | Grid voltage | Raw × 0.01 | V |
| I116 | Grid power | Raw × 0.1 − 3000 | W |
| I117 | Grid current | Raw × 0.01 − 300 | A |
| I118 | Battery current | Raw × 0.1 − 3000 | A |
| I119–120 | Firmware version components | Combined with C21; see below | — |

### Smart Meter Regulation Status (I6)

Although I6 is commonly referred to as `meter_connected`, practical testing revealed that this register does not simply indicate whether a smart meter is connected.

Its value depends on the access mode configured during smart meter pairing via C122.

| Access parameter | Operating mode | I6 | Measurement data available |
|---|---|---:|---|
| `access,0` | Measurement and regulation | 1 | Yes |
| `access,1` | Measurement only | 0 | Yes |
| — | No smart meter connected | 0 | No |

When a smart meter is paired in measurement-only mode (`access,1`), I6 remains at 0 even though the device is successfully connected and continues to provide valid measurement data through H311.

Consequently, I6 should be interpreted as an indicator of available smart meter-based power regulation rather than general smart meter connectivity.
A suitable, paired sensor is all that is required for this. Even in unregulated operating modes.

#### Implementation Notes

- Do not use I6 as the sole indicator of smart meter connectivity.
- Do not conditionally skip reading H311 based on I6.
- An I6 value of 0 does not necessarily indicate a disconnected or malfunctioning smart meter.
- Use C122 to obtain information about paired devices.

The distinction between measurement-only mode and measurement-and-regulation mode was experimentally verified during the development of Growatt BLE Tools.

The exact internal semantics of I6 have not been confirmed by the manufacturer.

### 2.1 Decoding notes

- Energy counters I71–78 are unsigned 32-bit values: `((high_word & 0xFFFF) << 16) | (low_word & 0xFFFF)`, multiplied by 0.1 kWh. The lower register address holds the high word. I79, I80 and I82 are single-word counters in the current definition.
- ASCII serial numbers use high byte followed by low byte in each word.
- The firmware display combines the low byte of I119, high byte and low byte of I120, each followed by a dot, then C21 with dots removed (`CombLBHBLB+ASCIIstrip(.)`).
- I14 bits 0–3 represent the heater relays for packs 1–4. Bit 0 was observed; the remaining assignments originate from firmware analysis. A set bit indicates a closed relay, not merely heating demand.
- Battery SOC and temperature addresses advance by 12 registers per pack. Zero temperature values are treated as unavailable for individual packs and PV inputs only.
- I114 is labelled inverter bus voltage, not battery voltage (I112). It is included in the register view but not in the current F3/F6 refresh definitions.
- I2 is an internal fault mask on NEXA, unlike the NOAH output power mapping. Do not reuse the NOAH map blindly.
- The signed-looking quantities use the explicit offsets shown above, not signed 16-bit conversion. The table documents the app's conventions rather than asserting all physical sign directions.

### 2.2 Fault masks

The supplementary register information distinguishes observed/confirmed meanings from inferred and firmware-derived assignments. I2, I3, I4 and I15 are masks; zero means no reported bits. I3 bit 2 (0x0004, grid undervoltage) and I4 bit 10 (0x0400, off-grid output voltage lost) are marked confirmed in the underlying community protocol analysis. Other I2–I4 bit meanings are inferred and should not be treated as verified diagnostics. I15 bits 0–3 identify protection faults in packs 1–4 according to firmware analysis; bits 4–8 refer to further packs in that analysis, not a claim that NEXA supports nine packs. The mask does not identify the underlying protection cause.

## 3. Holding registers (H)

| Register | Description | Conversion / format | Unit |
|---|---|---|---|
| H45 | Clock year | Year − 2000 | — |
| H46 | Clock month | 1–12 | — |
| H47 | Clock day | 1–31 | — |
| H48 | Clock hour | 0–23 | — |
| H49 | Clock minute | 0–59 | — |
| H50 | Clock second | 0–59 | — |
| H250 | Charge limit | Raw | % |
| H251 | Discharge limit | Raw | % |
| H253 | Accessory power | Raw | Not specified |
| H304 | Always on | 0 = Off; 1 = On | — |
| H305 | Inverter always on | 0 = Off; 1 = On | — |
| H310 | Meter grid export power | Raw | Not specified in asset |
| H311 | Meter grid import power | Raw | W (dashboard) |
| H313 | Number of accessories | Raw | — |
| H321 | Companion register for default output power write | Written as 0 with H322; meaning not established | — |
| H322 | Default output power | Raw | W |
| H323 | Export limitation enabled | 0 = Off; 1 = On | — |
| H324 | Export limit | Raw | % |
| H325 | Power+ 1000 W | 0 = Off; 1 = On | — |
| H326 | Grid charging enabled | 0 = Off; 1 = On | — |
| H327 | Off-grid output enabled | 0 = Off; 1 = On | — |

### 3.1 Timeslots

Nine slots use five consecutive registers each. The base address is `254 + 5 × (slot_number − 1)`.

| Slot | Start | End | Mode | Output power (W) | Enabled |
|---|---|---|---|---|---|
| 1 | H254 | H255 | H256 | H257 | H258 |
| 2 | H259 | H260 | H261 | H262 | H263 |
| 3 | H264 | H265 | H266 | H267 | H268 |
| 4 | H269 | H270 | H271 | H272 | H273 |
| 5 | H274 | H275 | H276 | H277 | H278 |
| 6 | H279 | H280 | H281 | H282 | H283 |
| 7 | H284 | H285 | H286 | H287 | H288 |
| 8 | H289 | H290 | H291 | H292 | H293 |
| 9 | H294 | H295 | H296 | H297 | H298 |

Start and end time are packed as `(hour << 8) | minute`; e.g. 18:30 = 0x121E. Modes are 0 = Load First, 1 = Battery First, 2 = Smart Self-Use. Enabled is 0 or 1. The app writes all five words together using FC16 and reads them back. Deletion writes five zero words.

### 3.2 System clock synchronization

H45–H50 hold the running local clock as six words (YY MM DD HH MM SS). Read all six using FC03 and write all six together using FC16, starting at decimal 45 (0x002D). Validate the acknowledgement and read back the clock, allowing for elapsed time. Local synchronization was tested on NEXA firmware 4.0.2.6. Persistence across device restarts is not established.

### 3.3 NEXA operating parameter writes

- H322 is written together with H321 = 0. The independent meaning of H321 is not established.
- H323 and H324 are written together. The app accepts export limits from 0 to 100%; a smart meter is required for the intended regulation.
- The app allows default output power up to 800 W, or 1000 W with H325 enabled. Disabling Power+ may reduce the default output power; H322 is read back afterward.
- H326 enables grid charging; it is not itself a guarantee that charging will start under every operating mode.
- H327 controls the off-grid output setting. I18 reports the actual output status and is read back separately. Changes may affect connected loads.
- H311 is read by the dashboard only when I6 reports a connected smart meter. H313 alone should not be relied on as a connectivity indicator.

## 4. Configuration registers (C)

| Register | Hex ID | Description | Format |
|---|---|---|---|
| C8 | 0x08 | Full device serial number | ASCII |
| C13 | 0x0D | Product identifier | ASCII integer; 72 = NEXA 2000 |
| C17 | 0x11 | Configured MQTT server | ASCII |
| C18 | 0x12 | Configured MQTT port | ASCII |
| C19 | 0x13 | Active server | ASCII |
| C21 | 0x15 | Firmware version component | ASCII |
| C55 | 0x37 | Router connection status | ASCII; 0 = OK |
| C56 | 0x38 | Wi-Fi SSID | ASCII |
| C60 | 0x3C | Server connection status | ASCII; 16 = OK |
| C102 | 0x66 | RF device list | ASCII |
| C122 | 0x7A | Paired Wi-Fi devices | ASCII |
| C123 | 0x7B | Wi-Fi discovery list | Decimal MAC addresses separated by & |
| C143 | 0x8F | Routed Modbus | ASCII |

Security-sensitive configuration identifiers and authentication material are intentionally omitted from this public reference. C31 is not listed as an implemented NEXA register: the running clock is handled through H45–H50.

C8 is used for full serial number identification; C13 selects the device profile. C55 and C60 status values above describe the app's normal-state interpretation, not a complete status enumeration. C122 is also used for accessory pairing and removal commands (ADD, CRL, DEL); C123 is used to reset and retrieve discovery results. C143 is read for diagnostics. These are structured protocol fields, not arbitrary writable text settings.

## 5. Recommended register read blocks

The NEXA dashboard uses the following FC04 blocks in one authenticated BLE session. The register reader also uses these boundaries for targeted refreshes where applicable.

| Start | Count | Range |
|---|---|---|
| 0 | 16 | I0–15 |
| 16 | 16 | I16–31 |
| 32 | 16 | I32–47 |
| 48 | 16 | I48–63 |
| 64 | 16 | I64–79 |
| 80 | 16 | I80–95 |
| 96 | 16 | I96–111 |
| 108 | 16 | I108–123 |

The last two blocks intentionally overlap. The app uses known block boundaries rather than assuming every individual read behaves identically. Failed blocks in the register reader can fall back to individual requested registers; the dashboard leaves missing blocks unavailable. The dashboard additionally queries C55/C60 and conditionally H311.

| Holding start | Count | Purpose |
|---|---|---|
| 45 | 6 | System clock |
| 250 | 2 | Charge/discharge limits |
| 254 | 15 | Timeslots 1–3 |
| 269 | 15 | Timeslots 4–6 |
| 284 | 15 | Timeslots 7–9 |
| 304 | 2 | Always-on settings |
| 322 | 6 | NEXA operating parameters |

## 6. Implementation recommendations

- Reuse authenticated BLE sessions, serialize requests and validate responses and CRCs.
- Preserve unavailable readings as unavailable rather than substituting zero.
- Verify writes by reading back the affected registers; do not assume every holding register is writable.
- Keep model-specific scaling and addresses separate from NOAH mappings.
- Do not log credentials or publish identifying device information.

## 7. Source code and further documentation

The primary implementation sources in this repository are:

- [`registers_nexa.txt`](app/src/main/assets/registers_nexa.txt) and [`register_info_nexa.txt`](app/src/main/assets/register_info_nexa.txt)
- `ble/RegisterReader.kt`, `ble/RegisterValues.kt`, `ble/DashboardReader.kt`, `ble/GrowattProtocol.kt`, `ble/BleConnection.kt`
- `NexaDashboard.kt`, `MainActivity.kt`, `LimitsScreen.kt`, `TimeslotScreen.kt`, `AccessoryScreen.kt`

Kotlin files are located under `app/src/main/java/io/github/nixo2/growattbletools/`. Supplementary fault information in the asset credits the Growatt NEXA/NOAH MQTT Wire Protocol analysis (15 November 2026). See also the community projects [Heliobridge](https://github.com/longsleep/heliobridge) and [Heliobind](https://github.com/longsleep/heliobind).

## 8. Contributing

Corrections and new mappings are welcome. Please include model, firmware, register type/address, raw values, proposed decoding, observed behavior and whether read/write access was tested. Remove serial numbers and credentials from shared logs. Distinguish observed results from inferred mappings.

---

*Independent community reference; not affiliated with or endorsed by Growatt.*

**Your battery. Your data. Your control.**
