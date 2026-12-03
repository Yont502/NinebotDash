// Copyright (c) 2026 Fancy (zyfzsi) <https://github.com/zyfzsi/NinebotDash>
// SPDX-License-Identifier: GPL-3.0-only
// Licensed under the GNU General Public License v3.0 with additional terms under Section 7 (see NOTICE).

package com.zyfzsi.ninebotdash.core.bms

import com.zyfzsi.ninebotdash.core.ble.BLEDiscoveredDevice
import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * 只读驱动：陆行 EM02 电量计（蓝牙名 EM2APP-xxxx）。
 *
 * 协议来自 Motexa v2.9.6 的反编译结果（`defpackage.sl1`），与陆行管家小程序 EM02 v70 同源：
 *  - BLE：Service FFE0 / Notify FFE1 / Write FFE2（write-with-response）；
 *  - 四条 Modbus RTU 0x03 只读请求，RTU 从站 1、CRC16(Modbus, 低字节在前)：
 *      device-info   01 03 0FA0 0059   (4000, 89 寄存器 → 数据 178B)
 *      realtime      01 03 0FFC 0036   (4092, 54 寄存器 → 数据 108B)
 *      binding-status 01 03 1068 002D  (4200, 45 寄存器 → 数据  90B)
 *      cycle-status  01 03 1038 0030   (4152, 48 寄存器 → 数据  96B)
 *  - 应答 01 03 len data… crcLo crcHi，帧长 = len + 5；
 *  - EM02 中继出来的多字节字段是**小端**（与标准 Modbus 大端不同），逐字段偏移见下方解析。
 *
 * 注意：本驱动只读取，不发送绑定/校准/写参数/升级等任何命令。
 */
class LuxingEM02Driver : BMSDriver {
    companion object {
        val BLE_PROFILE = BMSBLEProfile(
            preferredServiceUUIDs = listOf("FFE0"),
            fallbackServiceUUIDs = emptyList(),
            preferredNotifyUUIDs = listOf("FFE1"),
            preferredWriteUUIDs = listOf("FFE2"),
            nameHintPrefixes = listOf("EM2APP", "EM02"),
            manufacturerIds = emptyList(),
            skipMtuRequest = true,
            allowAnyNotifyCharacteristicFallback = false
        )

        private const val SLAVE = 0x01
        private const val READ_HOLDING = 0x03

        /** 四段请求：寄存器起始地址 → 寄存器数量 → 应答数据字节数（=数量×2）。 */
        private val BLOCKS =
            listOf(
                Triple(0x0FA0, 89, 178), // device-info
                Triple(0x0FFC, 54, 108), // realtime
                Triple(0x1068, 45, 90), // binding-status
                Triple(0x1038, 48, 96) // cycle-status
            )

        private const val DEVICE_INFO = 0
        private const val REALTIME = 1
        private const val BINDING = 2
        private const val CYCLE = 3

        private fun readFrame(
            startRegister: Int,
            registerCount: Int
        ): ByteArray {
            val body =
                byteArrayOf(
                    SLAVE.toByte(),
                    READ_HOLDING.toByte(),
                    ((startRegister shr 8) and 0xFF).toByte(),
                    (startRegister and 0xFF).toByte(),
                    ((registerCount shr 8) and 0xFF).toByte(),
                    (registerCount and 0xFF).toByte()
                )
            val crc = BMSChecksum.crc16Modbus(body)
            return body + byteArrayOf((crc and 0xFF).toByte(), ((crc shr 8) and 0xFF).toByte())
        }

        val DEVICE_INFO_FRAME = readFrame(BLOCKS[DEVICE_INFO].first, BLOCKS[DEVICE_INFO].second)
        val REALTIME_FRAME = readFrame(BLOCKS[REALTIME].first, BLOCKS[REALTIME].second)
        val BINDING_FRAME = readFrame(BLOCKS[BINDING].first, BLOCKS[BINDING].second)
        val CYCLE_FRAME = readFrame(BLOCKS[CYCLE].first, BLOCKS[CYCLE].second)

        private const val PROTOCOL_LABEL = "陆行 EM02"
        private const val MAX_CELLS = 30
        private const val MAX_TEMPS = 8
    }

    override val kind: BMSKind = BMSKind.LUXING
    override val bleProfile: BMSBLEProfile = BLE_PROFILE

    private var frameBuffer = ByteArray(0)
    private var pollCounter = 0

    override fun reset() {
        frameBuffer = ByteArray(0)
        pollCounter = 0
    }

    override fun matchConfidence(device: BLEDiscoveredDevice): Int {
        val upper = device.name.trim().uppercase()
        var score = 0
        if (upper.startsWith("EM2APP") || upper.startsWith("EM02")) score += 95
        if (device.advertisedServiceUUIDs.any { BMSChecksum.uuidMatches(it, "FFE0") }) {
            if (score > 0) score += 10
        }
        return score
    }

    override fun initialHandshakeFrames(): List<ByteArray> =
        listOf(DEVICE_INFO_FRAME.copyOf(), REALTIME_FRAME.copyOf())

    override fun nextPollFrames(
        uptimeSec: Double,
        connectedAtUptimeSec: Double,
        lastValidFrameUptimeSec: Double?,
        lastPollUptimeSec: Double?,
        pollIntervalSec: Double
    ): List<ByteArray> {
        val lastSent = lastPollUptimeSec ?: connectedAtUptimeSec
        if (uptimeSec - lastSent < pollIntervalSec) return emptyList()
        pollCounter += 1
        // 实时数据占一半轮次，绑定/循环状态各 1/4；设备信息只在握手发一次。
        return when (pollCounter % 4) {
            0, 2 -> listOf(REALTIME_FRAME.copyOf())
            1 -> listOf(BINDING_FRAME.copyOf())
            else -> listOf(CYCLE_FRAME.copyOf())
        }
    }

    override fun ingestNotification(
        chunk: ByteArray,
        telemetry: BMSTelemetry,
        nowWallMs: Long,
        uptimeSec: Double
    ): Pair<BMSTelemetry, BMSDecodeResult> {
        if (chunk.isEmpty()) return telemetry to BMSDecodeResult()

        // 与 Motexa 一致：最多保留 512 字节，避免异常对端把内存撑爆。
        val merged = ByteArrayOutputStream(frameBuffer.size + chunk.size).apply {
            write(frameBuffer)
            write(chunk)
        }.toByteArray()
        frameBuffer = if (merged.size <= 512) merged else merged.copyOfRange(merged.size - 512, merged.size)

        var validFrames = 0
        var droppedBytes = 0
        var telemetryUpdated = false
        var cur = telemetry

        while (true) {
            var headerAt = -1
            var block = -1
            var i = 0
            while (i <= frameBuffer.size - 3) {
                if ((frameBuffer[i].toInt() and 0xFF) == SLAVE &&
                    (frameBuffer[i + 1].toInt() and 0xFF) == READ_HOLDING
                ) {
                    val len = frameBuffer[i + 2].toInt() and 0xFF
                    val idx = BLOCKS.indexOfFirst { it.third == len }
                    if (idx >= 0) {
                        headerAt = i
                        block = idx
                        break
                    }
                }
                i++
            }
            if (headerAt < 0) {
                // 保留可能是帧头前缀的尾部 1~2 字节，其余丢弃。
                val tail =
                    when {
                        frameBuffer.size >= 2 &&
                            (frameBuffer[frameBuffer.size - 2].toInt() and 0xFF) == SLAVE &&
                            (frameBuffer[frameBuffer.size - 1].toInt() and 0xFF) == READ_HOLDING ->
                            frameBuffer.copyOfRange(frameBuffer.size - 2, frameBuffer.size)
                        frameBuffer.isNotEmpty() && (frameBuffer.last().toInt() and 0xFF) == SLAVE -> frameBuffer.copyOfRange(frameBuffer.size - 1, frameBuffer.size)
                        else -> ByteArray(0)
                    }
                droppedBytes += frameBuffer.size - tail.size
                frameBuffer = tail
                break
            }
            if (headerAt > 0) {
                droppedBytes += headerAt
                frameBuffer = frameBuffer.copyOfRange(headerAt, frameBuffer.size)
            }
            val dataLen = frameBuffer[2].toInt() and 0xFF
            val frameLen = dataLen + 5
            if (frameBuffer.size < frameLen) break

            val frame = frameBuffer.copyOfRange(0, frameLen)
            frameBuffer = frameBuffer.copyOfRange(frameLen, frameBuffer.size)

            val expectedCrc = BMSChecksum.crc16Modbus(frame, 0, frameLen - 2)
            val actualCrc = BMSChecksum.readUInt16LE(frame, frameLen - 2)
            if (expectedCrc != actualCrc) {
                droppedBytes += frameLen
                continue
            }

            cur =
                when (block) {
                    REALTIME -> parseRealtime(frame, cur, nowWallMs, uptimeSec)
                    BINDING -> parseBinding(frame, cur, nowWallMs, uptimeSec)
                    CYCLE -> parseCycle(frame, cur, nowWallMs, uptimeSec)
                    else -> parseDeviceInfo(frame, cur)
                }
            validFrames += 1
            telemetryUpdated = true
        }

        return cur to
            BMSDecodeResult(
                validFrames = validFrames,
                droppedBytes = droppedBytes,
                telemetryUpdated = telemetryUpdated,
                detectedKind = if (telemetryUpdated) BMSKind.LUXING else null,
                protocolLabel = if (telemetryUpdated) PROTOCOL_LABEL else null
            )
    }

    // ---- 解析（偏移基于整帧，含 3 字节头；字段小端） ----

    private fun parseRealtime(
        f: ByteArray,
        telemetry: BMSTelemetry,
        nowWallMs: Long,
        uptimeSec: Double
    ): BMSTelemetry {
        val cellCount = min(MAX_CELLS, f[3].toInt() and 0xFF)
        val mosfet =
            if ((f[5].toInt() and 0xFF) > 0) ((f[6].toInt() and 0xFF) - 40).toDouble() else null
        val balancing = if ((f[7].toInt() and 0xFF) > 0) true else null

        val tempCount = min(MAX_TEMPS, f[10].toInt() and 0xFF)
        val temps =
            (0 until tempCount)
                .map { ((f[11 + it].toInt() and 0xFF) - 40).toDouble() }
                .filter { it in -40.0..130.0 }

        val voltageRaw = BMSChecksum.readUInt32LE(f, 25)
        val voltage = if (voltageRaw > 0) voltageRaw / 1000.0 else null
        val current = BMSChecksum.readInt32LE(f, 29) / 100.0

        val cells =
            (0 until cellCount).mapNotNull {
                val raw = BMSChecksum.readUInt16LE(f, 33 + it * 2)
                if (raw == 0 || raw == 0xFFFF) null else raw / 1000.0
            }

        val designAh = scaleAh(BMSChecksum.readUInt16LE(f, 105))
        val actualAh = scaleAh(BMSChecksum.readUInt16LE(f, 107))
        val soc = (f[109].toInt() and 0xFF).takeIf { it <= 100 }

        val remaining =
            when {
                actualAh != null -> actualAh
                designAh != null && soc != null -> designAh * soc / 100.0
                else -> null
            }

        return telemetry
            .copy(
                socPercent = soc,
                packVoltageVolts = voltage,
                currentAmps = current,
                remainingCapacityAh = remaining,
                designCapacityAh = designAh,
                cellCount = if (cellCount > 0) cellCount else telemetry.cellCount,
                cellVoltagesVolts = cells,
                temperaturesC = temps,
                mosfetTempC = mosfet,
                balancingActive = balancing,
                detectedKind = BMSKind.LUXING,
                detectedProtocolLabel = PROTOCOL_LABEL,
                lastUpdatedMs = nowWallMs,
                lastUpdatedUptimeSec = uptimeSec
            ).withRefreshedDerivedMetrics()
    }

    private fun parseBinding(
        f: ByteArray,
        telemetry: BMSTelemetry,
        nowWallMs: Long,
        uptimeSec: Double
    ): BMSTelemetry {
        val localVoltage = BMSChecksum.readUInt32LE(f, 21)
        val localSoc = (f[25].toInt() and 0xFF).takeIf { it <= 100 }
        val localCapacity = scaleAh(BMSChecksum.readUInt16LE(f, 27))
        // 本地（模块自己测得的）数据只在电池侧没给实时值时兜底。
        return telemetry.copy(
            packVoltageVolts = telemetry.packVoltageVolts ?: localVoltage.takeIf { it > 0 }?.div(1000.0),
            socPercent = telemetry.socPercent ?: localSoc,
            designCapacityAh = telemetry.designCapacityAh ?: localCapacity,
            detectedKind = BMSKind.LUXING,
            detectedProtocolLabel = PROTOCOL_LABEL,
            lastUpdatedUptimeSec = uptimeSec,
            lastUpdatedMs = telemetry.lastUpdatedMs ?: nowWallMs
        )
    }

    private fun parseCycle(
        f: ByteArray,
        telemetry: BMSTelemetry,
        nowWallMs: Long,
        uptimeSec: Double
    ): BMSTelemetry {
        val cycles = BMSChecksum.readUInt16LE(f, 3)
        val chargingRaw = (f[94].toInt() and 0xFF)
        return telemetry.copy(
            cycleCount = if (cycles > 0) cycles else telemetry.cycleCount,
            chargeMosfetOn = if (chargingRaw <= 1) chargingRaw == 1 else telemetry.chargeMosfetOn,
            detectedKind = BMSKind.LUXING,
            detectedProtocolLabel = PROTOCOL_LABEL,
            lastUpdatedUptimeSec = uptimeSec,
            lastUpdatedMs = telemetry.lastUpdatedMs ?: nowWallMs
        )
    }

    private fun parseDeviceInfo(
        f: ByteArray,
        telemetry: BMSTelemetry
    ): BMSTelemetry {
        val model = BMSChecksum.asciiPrintable(f, 67, 67 + 26)
        val hardware = BMSChecksum.readUInt16LE(f, 129)
        val boot = f[131].toInt() and 0xFF
        val software = f[132].toInt() and 0xFF
        return telemetry.copy(
            deviceModel = model.ifEmpty { telemetry.deviceModel },
            firmwareVersion = "HW$hardware / BOOT$boot / SW$software",
            detectedKind = BMSKind.LUXING,
            detectedProtocolLabel = PROTOCOL_LABEL
        )
    }

    private fun scaleAh(raw: Int): Double? =
        if (raw == 0 || raw == 0xFFFF) null else raw / 10.0
}
