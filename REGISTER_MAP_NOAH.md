# Growatt NOAH 2000 – Register Map

## Introduction

This document provides an overview of the registers used by **Growatt BLE Tools** to communicate with the Growatt NOAH 2000 battery storage system via Bluetooth Low Energy (BLE).

The register mappings are based on protocol analysis, reverse engineering, community research and practical testing during the development of Growatt BLE Tools.

This document is intended to help developers implement their own local monitoring, configuration and control solutions without relying on the Growatt Cloud.

It is not an official manufacturer specification and does not claim to cover the complete register space.

## 1. Register Types

All register addresses in this document are decimal unless explicitly stated otherwise.

| Prefix | Register type | Read function | Write function |
|---|---|---|---|
| I | Input Register | Modbus FC04 | — |
| H | Holding Register | Modbus FC03 | Modbus FC16 |
| C | Configuration Register | Growatt 0x19 | Growatt 0x18 |

Input and Holding Registers contain 16-bit words. Configuration Registers use the Growatt-specific configuration protocol and are not standard Modbus registers.

Write support depends on the individual register.

## 2. Input Registers (I)

| Register | Description | Conversion | Unit |
|---|---|---|---|
| I2 | Output power | Raw | W |
| I7 | Total PV power | Raw | W |
| I8 | Operating mode | Enumeration | — |
| I10 | Battery operating status | Enumeration | — |
| I11 | Battery charging power | Raw − 30000 | W |
| I12 | Number of stacked batteries | Raw | — |
| I13 | Total state of charge | Raw | % |
| I14 | Battery heater status | Bitmask | — |
| I21–28 | Device serial number | ASCII | — |
| I29 | Battery 1 SOC | Raw | % |
| I30 | Battery 1 temperature | Raw × 0.1 − 273.1 | °C |
| I41 | Battery 2 SOC | Raw | % |
| I42 | Battery 2 temperature | Raw × 0.1 − 273.1 | °C |
| I53 | Battery 3 SOC | Raw | % |
| I54 | Battery 3 temperature | Raw × 0.1 − 273.1 | °C |
| I65 | Battery 4 SOC | Raw | % |
| I66 | Battery 4 temperature | Raw × 0.1 − 273.1 | °C |
| I71–72 | Daily PV energy | UINT32 × 0.1 | kWh |
| I73–74 | Monthly PV energy | UINT32 × 0.1 | kWh |
| I75–76 | Yearly PV energy | UINT32 × 0.1 | kWh |
| I77–78 | Total PV energy | UINT32 × 0.1 | kWh |
| I90 | Charge limit | Raw | % |
| I91 | Discharge limit | Raw | % |
| I92 | PV1 voltage | Raw × 0.01 | V |
| I93 | PV1 current | Raw × 0.01 | A |
| I94 | PV1 temperature | Raw × 0.1 − 273.1 | °C |
| I95 | PV2 voltage | Raw × 0.01 | V |
| I96 | PV2 current | Raw × 0.01 | A |
| I97 | PV2 temperature | Raw × 0.1 − 273.1 | °C |
| I98 | NOAH device temperature | Raw × 0.1 − 273.1 | °C |
| I99 | Maximum cell voltage | Raw × 0.001 | V |
| I100 | Minimum cell voltage | Raw × 0.001 | V |
| I101 | Battery cycle count | Raw | — |
| I102 | State of health (SOH) | Raw | % |
| I109 | Output voltage | Raw × 0.01 | V |
| I119–120 | Firmware version components | Combined byte decoding | — |

### 2.1 Operating Mode (I8)

| Value | Description |
|---:|---|
| 0 | Load First |
| 1 | Battery First |
| 2 | Smart Self-Use |

### 2.2 Battery Operating Status (I10)

| Value | Description |
|---:|---|
| 0 | Idle |
| 1 | Charging |
| 2 | Discharging |

### 2.3 Battery Heater Status (I14)

The heater status is represented by a bitmask. Each bit corresponds to an individual battery in the stack.

| Bit | Mask | Description |
|---:|---:|---|
| 0 | 0x0001 | Battery 1 heater active |
| 1 | 0x0002 | Battery 2 heater active |
| 2 | 0x0004 | Battery 3 heater active |
| 3 | 0x0008 | Battery 4 heater active |

Multiple heaters may be active simultaneously.

### 2.4 Battery Stack Layout

The NOAH supports up to four stacked batteries. The number of installed batteries is reported by I12.

Individual battery SOC and temperature registers follow a regular address pattern with an offset of 12 registers per battery.

```text
SOC register         = 29 + 12 × battery_index
Temperature register = 30 + 12 × battery_index
```

The battery index is zero-based (0–3).

For individual battery and PV temperatures, a raw value of zero is treated as unavailable rather than converted into a temperature.

### 2.5 32-bit Energy Values

Energy counters occupy two consecutive 16-bit registers.

The register with the lower address contains the high word, and the register with the higher address contains the low word.

```text
raw_value = (high_word << 16) | low_word
energy_kWh = raw_value × 0.1
```

Both words must be interpreted as unsigned values.

Reading only the low word may produce apparently valid results at low energy values but will fail once the counter exceeds 65535.

## 3. Holding Registers (H)

### 3.1 System Clock

The running system clock is stored in six consecutive Holding Registers.

| Register | Description | Format |
|---|---|---|
| H45 | Year | Year − 2000 |
| H46 | Month | 1–12 |
| H47 | Day | 1–31 |
| H48 | Hour | 0–23 |
| H49 | Minute | 0–59 |
| H50 | Second | 0–59 |

Example:

```text
H45–H50: 26, 12, 5, 18, 18, 42

Decoded: 2026-12-05 18:18:42
```

#### Local Clock Synchronization

The system clock can be synchronized directly using Modbus FC16 to write all six registers in a single operation.

```text
Read:
  Function: 0x03
  Start address: 45 (0x002D)
  Register count: 6

Write:
  Function: 0x10
  Start address: 45 (0x002D)
  Register count: 6
```

The following procedure is recommended:

1. Establish and authenticate the BLE connection.
2. Obtain the current local date and time.
3. Write H45–H50 in a single FC16 request.
4. Validate the Modbus write response.
5. Read H45–H50 again to verify the updated clock.

Direct clock synchronization has been successfully tested on both the NOAH 2000 and NEXA 2000.

The updated clock continues running after the BLE connection has been closed. No internet connection, vendor app or device restart is required.

Long-term clock drift and persistence across device restarts remain subjects for further investigation.

### 3.2 Operating Parameters

| Register | Description | Unit |
|---|---|---|
| H250 | Charge limit | % |
| H251 | Discharge limit | % |
| H252 | Default output power | W |

### 3.3 Timeslots

The NOAH provides nine configurable timeslots. Each timeslot occupies five consecutive Holding Registers.

| Timeslot | Start time | End time | Operating mode | Output power | Enabled |
|---:|---|---|---|---|---|
| 1 | H254 | H255 | H256 | H257 | H258 |
| 2 | H259 | H260 | H261 | H262 | H263 |
| 3 | H264 | H265 | H266 | H267 | H268 |
| 4 | H269 | H270 | H271 | H272 | H273 |
| 5 | H274 | H275 | H276 | H277 | H278 |
| 6 | H279 | H280 | H281 | H282 | H283 |
| 7 | H284 | H285 | H286 | H287 | H288 |
| 8 | H289 | H290 | H291 | H292 | H293 |
| 9 | H294 | H295 | H296 | H297 | H298 |

The start address of a timeslot can be calculated as follows:

```text
start_address = 254 + 5 × (timeslot_number − 1)
```

#### Timeslot Structure

| Offset | Description | Format |
|---:|---|---|
| +0 | Start time | Packed hour/minute |
| +1 | End time | Packed hour/minute |
| +2 | Operating mode | 0–2 |
| +3 | Output power | Watts |
| +4 | Enabled | 0 = Disabled, 1 = Enabled |

#### Time Encoding

Timeslot start and end times are stored in a single 16-bit register.

The high byte contains the hour, and the low byte contains the minute.

```text
hour   = (raw_value >> 8) & 0xFF
minute = raw_value & 0xFF

raw_value = (hour << 8) | minute
```

Example:

```text
18:30 = 0x121E = 4638
```

Growatt BLE Tools writes all five registers of a timeslot together using FC16 and subsequently reads them back for verification.

### 3.4 Smart Meter and Accessories

| Register | Description | Unit |
|---|---|---|
| H310 | Smart meter grid export power | W |
| H311 | Smart meter grid import power | W |
| H313 | Number of accessories | — |

H313 should not be used as the sole indicator of smart meter connectivity. A value of zero has been observed even with a paired and operational smart meter.

## 4. Configuration Registers (C)

Configuration Registers are accessed using the Growatt-specific query and configuration functions.

The register identifiers below are shown in both decimal and hexadecimal notation.

| Register | Hex ID | Description | Format |
|---|---|---|---|
| C8 | 0x08 | Full device serial number | ASCII |
| C13 | 0x0D | Product identifier | ASCII integer |
| C17 | 0x11 | Configured MQTT server | ASCII |
| C18 | 0x12 | Configured MQTT port | ASCII |
| C19 | 0x13 | Active server | ASCII |
| C21 | 0x15 | Firmware version | ASCII |
| C31 | 0x1F | Clock synchronization timestamp (under investigation) | ASCII datetime |
| C55 | 0x37 | Router connection status | ASCII integer |
| C56 | 0x38 | Wi-Fi SSID | ASCII |
| C60 | 0x3C | Server connection status | ASCII integer |
| C102 | 0x66 | RF device list | ASCII |
| C122 | 0x7A | Paired Wi-Fi devices | ASCII |
| C123 | 0x7B | Wi-Fi device discovery list | MAC address list |
| C143 | 0x8F | Routed Modbus | ASCII |

Security-sensitive configuration registers are intentionally excluded from this public register map.

### 4.1 Device Identification

C8 returns the full device serial number.

The BLE advertisement name of a NOAH may contain only the last twelve characters of its full serial number.

C13 identifies the product model:

| Value | Product |
|---:|---|
| 61 | Growatt NOAH 2000 |
| 72 | Growatt NEXA 2000 |

These values are transmitted as ASCII strings, not binary integers.

### 4.2 Connection Status

The following values have been observed during normal operation:

| Register | Value | Description |
|---|---:|---|
| C55 | 0 | Router connection OK |
| C60 | 16 | Server connection OK |

Other possible status values have not been fully mapped.

### 4.3 Clock Synchronization Timestamp (C31)

C31 uses the following ASCII date/time format:

```text
YYYY-MM-DD HH:MM:SS
```

Example:

```text
2026-12-05 18:18:42
```

The exact relationship between C31 and the running system clock has not yet been conclusively established.

Writing C31 did not reliably update the running clock during our experiments. Direct synchronization using H45–H50 was successful.

## 5. Recommended Register Read Blocks

### 5.1 Input Registers

During development, we encountered problems when reading certain Input Registers individually or in small groups.

The following 16-register blocks have been successfully used by Growatt BLE Tools:

| Start address | Count | Register range |
|---:|---:|---|
| 0 | 16 | I0–15 |
| 16 | 16 | I16–31 |
| 32 | 16 | I32–47 |
| 48 | 16 | I48–63 |
| 64 | 16 | I64–79 |
| 80 | 16 | I80–95 |
| 96 | 16 | I96–111 |
| 108 | 16 | I108–123 |

The last two blocks intentionally overlap.

In particular, problems were observed when attempting to read:

- I109 – Output voltage
- I119–120 – Firmware version components

Reading these registers as part of the larger blocks resolved the observed issues.

Developers experiencing incomplete responses, missing values or failed register requests may therefore want to try these block boundaries instead of individual register requests.

The reason for this behavior is not yet fully understood and may depend on the device firmware.

### 5.2 Timeslot Registers

All nine timeslots can be retrieved efficiently using three FC03 requests:

| Start address | Count | Register range | Timeslots |
|---:|---:|---|---|
| 254 | 15 | H254–268 | 1–3 |
| 269 | 15 | H269–283 | 4–6 |
| 284 | 15 | H284–298 | 7–9 |

Reading all three blocks within a single BLE session avoids unnecessary connection and authentication cycles.

### 5.3 System Clock Registers

| Start address | Count | Register range |
|---:|---:|---|
| 45 | 6 | H45–50 |

The system clock should be read and written as a complete six-register block.

## 6. Implementation Recommendations

Based on practical experience with the NOAH 2000, the following recommendations may help improve reliability:

- Prefer known working register block boundaries.
- Reuse an authenticated BLE connection for multiple consecutive register requests.
- Validate protocol responses and Modbus CRC values.
- Wait for the response to each request before issuing the next request.
- Verify configuration changes by reading back the affected registers.
- Interpret multi-register values using the correct word and byte order.
- Distinguish unavailable register values from valid zero readings.
- Avoid assuming that every Holding Register is writable.
- Keep unknown or experimentally identified registers separate from confirmed mappings.
- Avoid logging credentials or other sensitive configuration data.

## 7. Source Code and Further Documentation

The register definitions and their implementation are available in the Growatt BLE Tools Android source code.

Relevant files include:

- `registers_noah.txt` – NOAH register definitions
- `register_info_noah.txt` – Additional register descriptions
- `RegisterReader.kt` – Register reading and decoding
- `RegisterValues.kt` – Shared register value conversions
- `GrowattProtocol.kt` – Growatt protocol and Modbus implementation
- `BleConnection.kt` – BLE communication
- `TimeslotScreen.kt` – Timeslot configuration and time encoding

The register definitions are actively maintained and may contain more recent changes than this document.

## 8. Contributing

Additional register mappings, corrections and protocol findings are welcome.

When reporting new findings, please include the following information where available:

- Device model
- Firmware version
- Register type and address
- Raw register values
- Proposed interpretation and scaling
- Observed behavior
- Whether read and/or write access has been tested

Please remove device serial numbers, credentials and other sensitive information from shared diagnostic logs.

Community contributions help improve interoperability and make fully local operation of Growatt battery storage systems more accessible.

---

*This is an independent, community-driven technical reference. It is not affiliated with or endorsed by Growatt.*

**Your battery. Your data. Your control.**