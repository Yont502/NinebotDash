// Copyright (c) 2026 Fancy (zyfzsi) <https://github.com/zyfzsi/NinebotDash>
// SPDX-License-Identifier: GPL-3.0-only
// Licensed under the GNU General Public License v3.0 with additional terms under Section 7 (see NOTICE).

package com.zyfzsi.ninebotdash.core

import com.zyfzsi.ninebotdash.core.stream.NinebotDashboardModel
import com.zyfzsi.ninebotdash.core.stream.NinebotTransportCodec
import com.zyfzsi.ninebotdash.core.stream.ZeehoFrameSize
import com.zyfzsi.ninebotdash.core.stream.ZeehoPxcDiscovery
import com.zyfzsi.ninebotdash.core.stream.ZeehoPxcProtocol
import com.zyfzsi.ninebotdash.core.stream.ZeehoPxcPorts
import com.zyfzsi.ninebotdash.core.telemetry.DashboardBrand
import com.zyfzsi.ninebotdash.core.telemetry.DashboardScreenSize
import com.zyfzsi.ninebotdash.core.telemetry.DashboardTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ZeehoPxcProtocolTest {

    @Test
    fun zeehoSixTwoInchModelSpecsAnd60FpsOption() {
        val model = NinebotDashboardModel.ZEEHO_SIX_TWO_INCH
        assertEquals(DashboardBrand.ZEEHO, model.brand)
        assertTrue(DashboardBrand.ZEEHO.isCastingSupported)
        assertEquals(DashboardScreenSize.SIX_TWO_INCH, model.screenSize)
        assertEquals(1024, model.width)
        assertEquals(480, model.height)
        assertEquals(NinebotTransportCodec.H264_ZEEHO_TCP, model.codec)
        assertEquals("192.168.0.1", model.defaultIp)
        assertEquals(60, model.maxFps)
        assertEquals(listOf(12, 15, 20, 25, 30, 60), model.availableFpsOptions)
        assertTrue(NinebotDashboardModel.isKnownDefaultIp("192.168.0.1"))
        assertEquals(2_500_000, model.recommendedBitrate(25))
        assertEquals(3_000_000, model.recommendedBitrate(30))
        assertEquals(6_000_000, model.recommendedBitrate(60))

        for (nb in listOf(
            NinebotDashboardModel.FIVE_INCH,
            NinebotDashboardModel.FOUR_THREE_INCH,
            NinebotDashboardModel.SEVEN_INCH
        )) {
            assertEquals(DashboardBrand.NINEBOT, nb.brand)
            assertEquals(listOf(12, 15, 20, 25, 30), nb.availableFpsOptions)
            assertFalse(nb.availableFpsOptions.contains(60))
        }

        for (theme in DashboardTheme.entries) {
            assertTrue("${theme.rawValue} should support ZEEHO 6.2\"", theme.compatibility.supports(model))
        }
    }

    @Test
    fun mediaSizeNegotiationHandlesAll62InchVariants() {
        assertEquals(ZeehoFrameSize(1024, 480), ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(1024, 480)))
        assertEquals(ZeehoFrameSize(1024, 480), ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(1024, 488)))
        assertEquals(ZeehoFrameSize(1024, 484), ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(1024, 484)))
        assertEquals(ZeehoFrameSize(2048, 968), ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(2048, 968)))
        assertNull(ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(1023, 480)))
        assertNull(ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(480, 1024)))
        assertNull(ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(200, 100)))
    }

    @Test
    fun ae3FiveInchNegotiatesNative1600x770AndListensBothPortSets() {
        assertEquals(ZeehoFrameSize(1600, 770), ZeehoFrameSize.negotiateSixTwoInch(ZeehoFrameSize(1600, 770)))
        val auto = ZeehoPxcPorts.ANDROID_AE3_AUTO
        val ports = auto.listenPorts().toSet()
        assertTrue(ports.containsAll(setOf(10922, 10921, 10920, 10711, 10710)))
        assertTrue(auto.isVideo(10920) && auto.isVideo(10710))
        assertTrue(auto.isAuxiliary(10921) && auto.isAuxiliary(10711))
        val model = NinebotDashboardModel.ZEEHO_AE3_FIVE_INCH
        assertEquals(1600, model.width)
        assertEquals(770, model.height)
        assertEquals(NinebotTransportCodec.H264_ZEEHO_TCP, model.codec)
    }

    @Test
    fun wireFramingControlAuxiliaryAndH264RoundTrip() {
        val rawPayload = "{\"status\":true}\u0000".toByteArray(Charsets.UTF_8)
        val encodedCtrl = ZeehoPxcProtocol.encodeControl(0x7000_0011, identifier = 77, payload = rawPayload)
        val decodedCtrl = ZeehoPxcProtocol.readControl(ByteArrayInputStream(encodedCtrl))
        assertEquals(0x7000_0011, decodedCtrl.command)
        assertEquals(77, decodedCtrl.identifier)
        assertEquals("{\"status\":true}", ZeehoPxcProtocol.payloadStringTrimmingNul(decodedCtrl.payload))

        // Corrupted XOR checksum must throw IOException
        val corrupted = encodedCtrl.copyOf()
        corrupted[8] = (corrupted[8].toInt() xor 0xFF).toByte()
        var threw = false
        try {
            ZeehoPxcProtocol.readControl(ByteArrayInputStream(corrupted))
        } catch (_: IOException) {
            threw = true
        }
        assertTrue("Expected IOException for bad XOR checksum", threw)

        // Auxiliary + media configuration reply
        val cfg = ZeehoPxcProtocol.encodeMediaConfiguration(ZeehoFrameSize(1024, 480))
        assertEquals(8, cfg.size)
        val cfgBb = ByteBuffer.wrap(cfg).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(2, cfgBb.int)
        assertEquals(1024, cfgBb.short.toInt() and 0xFFFF)
        assertEquals(480, cfgBb.short.toInt() and 0xFFFF)

        val auxEncoded = ZeehoPxcProtocol.encodeAuxiliary(0x11, token = 55, payload = cfg)
        val auxDecoded = ZeehoPxcProtocol.readAuxiliary(ByteArrayInputStream(auxEncoded))
        assertEquals(0x11, auxDecoded.command)
        assertEquals(55, auxDecoded.token)
        assertArrayEquals(cfg, auxDecoded.payload)

        // Pull frame check (0x0072 empty payload)
        val pullBytes = ZeehoPxcProtocol.encodeAuxiliary(0x0072, token = 0)
        assertTrue(ZeehoPxcProtocol.isPullFrameRequest(ZeehoPxcProtocol.readAuxiliary(ByteArrayInputStream(pullBytes))))

        // H.264 first frame 8B zero prefix vs subsequent frames
        val annexB = byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1F)
        val firstPkt = ZeehoPxcProtocol.encodeH264Frame(annexB, includePrefix = true)
        assertEquals(8 + 4 + annexB.size, firstPkt.size)
        assertArrayEquals(ByteArray(8), firstPkt.copyOfRange(0, 8))
        assertEquals(annexB.size, ByteBuffer.wrap(firstPkt, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int)
        assertArrayEquals(annexB, firstPkt.copyOfRange(12, firstPkt.size))

        val nextPkt = ZeehoPxcProtocol.encodeH264Frame(annexB, includePrefix = false)
        assertEquals(4 + annexB.size, nextPkt.size)
        assertEquals(annexB.size, ByteBuffer.wrap(nextPkt, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int)
        assertArrayEquals(annexB, nextPkt.copyOfRange(4, nextPkt.size))

        // MotoPlay extension ack
        assertNotNull(ZeehoPxcProtocol.extensionAckReply(ZeehoPxcProtocol.ControlFrame(0x103b0, 9, ByteArray(0))))
    }

    @Test
    fun discoveryCandidatesPrioritizePreferredPreviousAndGateway() {
        val list = ZeehoPxcDiscovery.candidates(
            localIp = "192.168.0.102",
            prefixLength = 24,
            preferredIp = "192.168.0.50",
            previousIp = "192.168.0.20"
        )
        assertFalse(list.contains("192.168.0.102"))
        assertEquals("192.168.0.50", list[0])
        assertEquals("192.168.0.20", list[1])
        assertEquals("192.168.0.1", list[2])
        assertEquals("192.168.0.254", list[3])
        assertEquals(253, list.size)
    }
}
