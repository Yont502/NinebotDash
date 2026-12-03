// Copyright (c) 2026 Fancy (zyfzsi) <https://github.com/zyfzsi/NinebotDash>
// SPDX-License-Identifier: GPL-3.0-only
// Licensed under the GNU General Public License v3.0 with additional terms under Section 7 (see NOTICE).

package com.zyfzsi.ninebotdash.core

import com.zyfzsi.ninebotdash.core.bms.BMSChecksum
import com.zyfzsi.ninebotdash.core.bms.BMSTelemetry
import com.zyfzsi.ninebotdash.core.bms.LuxingEM02Driver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LuxingEM02DriverTest {
    private fun putU16LE(
        buf: ByteArray,
        at: Int,
        value: Int
    ) {
        buf[at] = (value and 0xFF).toByte()
        buf[at + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun putU32LE(
        buf: ByteArray,
        at: Int,
        value: Long
    ) {
        buf[at] = (value and 0xFF).toByte()
        buf[at + 1] = ((value shr 8) and 0xFF).toByte()
        buf[at + 2] = ((value shr 16) and 0xFF).toByte()
        buf[at + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun withCrc(frame: ByteArray): ByteArray {
        val crc = BMSChecksum.crc16Modbus(frame, 0, frame.size - 2)
        frame[frame.size - 2] = (crc and 0xFF).toByte()
        frame[frame.size - 1] = ((crc shr 8) and 0xFF).toByte()
        return frame
    }

    /** 构造一帧 realtime 应答（01 03 108 data… crc），字段偏移与 EM02 一致。 */
    private fun realtimeFrame(): ByteArray {
        val frame = ByteArray(108 + 5)
        frame[0] = 0x01
        frame[1] = 0x03
        frame[2] = 108.toByte()
        frame[3] = 3 // 单体数
        frame[4] = 1 // 电池类型
        frame[5] = 1 // MOS 温度有效
        frame[6] = (25 + 40).toByte()
        frame[10] = 0 // 无温度探针
        putU16LE(frame, 23, 480) // 协议功率原值（未使用）
        putU32LE(frame, 25, 48_000L) // 48.000 V
        putU32LE(frame, 29, 1_000L) // 10.00 A
        putU16LE(frame, 33, 3_300)
        putU16LE(frame, 35, 3_310)
        putU16LE(frame, 37, 3_320)
        putU16LE(frame, 105, 300) // 30.0 Ah
        putU16LE(frame, 107, 150) // 15.0 Ah
        frame[109] = 50 // SOC
        frame[110] = 99 // SOH
        return withCrc(frame)
    }

    @Test
    fun parsesRealtimeFrameIntoTelemetry() {
        val driver = LuxingEM02Driver()
        val (telemetry, result) =
            driver.ingestNotification(
                realtimeFrame(),
                BMSTelemetry(),
                nowWallMs = 1_000L,
                uptimeSec = 1.0
            )

        assertEquals(1, result.validFrames)
        assertTrue(result.telemetryUpdated)
        assertEquals(50, telemetry.socPercent)
        assertEquals(48.0, telemetry.packVoltageVolts!!, 0.001)
        assertEquals(10.0, telemetry.currentAmps!!, 0.001)
        assertEquals(30.0, telemetry.designCapacityAh!!, 0.001)
        assertEquals(15.0, telemetry.remainingCapacityAh!!, 0.001)
        assertEquals(listOf(3.3, 3.31, 3.32), telemetry.cellVoltagesVolts)
        assertEquals(25.0, telemetry.mosfetTempC!!, 0.001)
    }

    @Test
    fun rejectsFrameWithBadCrc() {
        val bad = realtimeFrame()
        bad[bad.size - 1] = (bad[bad.size - 1].toInt() xor 0xFF).toByte()
        val (telemetry, result) =
            LuxingEM02Driver().ingestNotification(bad, BMSTelemetry(), 1_000L, 1.0)
        assertEquals(0, result.validFrames)
        assertEquals(null, telemetry.socPercent)
    }

    @Test
    fun pollFramesUseDocumentedModbusRequests() {
        val driver = LuxingEM02Driver()
        val handshake = driver.initialHandshakeFrames()
        // 设备信息 + 实时数据；四条请求都是 01 03 + 寄存器区 + CRC16(Modbus)
        assertEquals("01030FA0005986C6", handshake[0].joinToString("") { "%02X".format(it) })
        assertEquals("01030FFC003606F8", handshake[1].joinToString("") { "%02X".format(it) })
        val later = (1..8).flatMap { driver.nextPollFrames(it.toDouble(), 0.0, null, null, 0.0) }
        val hex = later.map { frame -> frame.joinToString("") { "%02X".format(it) } }.toSet()
        assertTrue(hex.contains("01031068002D00CB") || hex.contains("010310380030C0D3"))
    }
}
