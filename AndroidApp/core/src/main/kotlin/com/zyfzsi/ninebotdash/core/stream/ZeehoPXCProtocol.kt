// Copyright (c) 2026 Fancy (zyfzsi) <https://github.com/zyfzsi/NinebotDash>
// SPDX-License-Identifier: GPL-3.0-only
// Licensed under the GNU General Public License v3.0 with additional terms under Section 7 (see NOTICE).

package com.zyfzsi.ninebotdash.core.stream

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Negotiated video frame dimensions for a ZEEHO instrument cluster.
 * PXC/MotoPlay wire framing, handshake command IDs, RSA HUID challenge, and 6.2-inch media size negotiation
 * reference the open-source `xmz28/CarWithin` (GPL-3.0-or-later) protocol research.
 */
data class ZeehoFrameSize(val width: Int, val height: Int) {
    override fun toString(): String = "${width}×${height}"

    companion object {
        val STANDARD_62 = ZeehoFrameSize(1024, 480)

        /**
         * Resolves output H.264 encoder & media-reply dimensions for ZEEHO 6.2-inch instruments.
         * - 1024×480 and 1024×488 keep the standard 1024×480 macroblock-aligned output.
         * - AE6 1024×484 keeps native 1024×484 output.
         * - Newer high-res 6.2-inch panels (e.g. AE4i Pro+ 2048×968) or valid even landscape
         *   resolutions (480..2048 × 272..1080) are accepted verbatim for broad temporary test compatibility.
         */
        fun negotiateSixTwoInch(reported: ZeehoFrameSize): ZeehoFrameSize? {
            if (reported.width == 1024) {
                when (reported.height) {
                    480, 488 -> return STANDARD_62
                    484 -> return ZeehoFrameSize(1024, 484)
                }
            }
            if (reported.width in 480..2048 &&
                reported.height in 272..1080 &&
                reported.width >= reported.height &&
                reported.width % 2 == 0 &&
                reported.height % 2 == 0
            ) {
                return reported
            }
            return null
        }
    }
}

/**
 * TCP port layout for the Android PXC / MotoPlay reverse-connect protocol.
 *
 * 两代极核仪表的回连端口：
 *  - 6.2 寸（AE2/AE4/AE6 等）：控制 10922 / 辅助 10921 / 视频 10920；
 *  - AE3 5 寸（CFDL29）：实测**两组都支持**——10921/10920 在监听时优先连这一组，
 *    该组未监听时改连 10711/10710。
 * [ANDROID_AE3_AUTO] 同时监听两套辅助/视频端口，仪表连哪一组都能用。
 */
data class ZeehoPxcPorts(
    val control: Int = 10922,
    val auxiliary: Int = 10921,
    val video: Int = 10920,
    val announcement: Int = 10930,
    val auxiliaryAlt: Int? = null,
    val videoAlt: Int? = null
) {
    /** 需要 bind 的全部本地端口（辅助/视频可能有第二套）。 */
    fun listenPorts(): IntArray =
        intArrayOf(control, auxiliary, video) + listOfNotNull(auxiliaryAlt, videoAlt)

    fun isVideo(port: Int): Boolean = port == video || port == videoAlt

    fun isAuxiliary(port: Int): Boolean = port == auxiliary || port == auxiliaryAlt

    fun describe(): String = listenPorts().joinToString("/")

    companion object {
        val ANDROID = ZeehoPxcPorts(control = 10922, auxiliary = 10921, video = 10920, announcement = 10930)

        /** 极核 AE3 5 寸：辅助 10711 / 视频 10710。 */
        val ANDROID_AE3 = ZeehoPxcPorts(control = 10922, auxiliary = 10711, video = 10710, announcement = 10930)

        /** 两代仪表一起兼容：6.2 与 AE3 的辅助/视频端口都监听。 */
        val ANDROID_AE3_AUTO = ZeehoPxcPorts(
            control = 10922,
            auxiliary = 10921,
            video = 10920,
            announcement = 10930,
            auxiliaryAlt = 10711,
            videoAlt = 10710
        )
    }
}

/**
 * Pure JVM wire-framing utilities for ZEEHO PXC / MotoPlay TCP control, auxiliary, and pull-mode H.264 channels.
 * Aligned 1:1 with iOS `ZeehoPXCProtocol.swift` and `xmz28/CarWithin`.
 */
object ZeehoPxcProtocol {
    const val MAX_CONTROL_LENGTH = 65_536
    const val MAX_AUXILIARY_PAYLOAD = 8_192
    const val MAX_VIDEO_FRAME_BYTES = 8 * 1_024 * 1_024

    data class ControlFrame(
        val command: Int,
        val identifier: Int,
        val payload: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ControlFrame) return false
            return command == other.command && identifier == other.identifier && payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var res = command
            res = 31 * res + identifier
            res = 31 * res + payload.contentHashCode()
            return res
        }
    }

    data class AuxiliaryFrame(
        val command: Int,
        val token: Int,
        val payload: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is AuxiliaryFrame) return false
            return command == other.command && token == other.token && payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var res = command
            res = 31 * res + token
            res = 31 * res + payload.contentHashCode()
            return res
        }
    }

    fun readExact(input: InputStream, size: Int): ByteArray {
        if (size < 0 || size > MAX_VIDEO_FRAME_BYTES) {
            throw IOException("极核 TCP 读取长度异常 ($size)")
        }
        if (size == 0) return ByteArray(0)
        val buf = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val n = input.read(buf, offset, size - offset)
            if (n < 0) throw EOFException("极核仪表连接已关闭")
            offset += n
        }
        return buf
    }

    /** 16-byte little-endian header: `[command, size, command ^ size, identifier]` + payload. */
    fun encodeControl(command: Int, identifier: Int = 0, payload: ByteArray = ByteArray(0)): ByteArray {
        if (payload.size > MAX_CONTROL_LENGTH - 16) {
            throw IOException("极核控制帧过长 (${payload.size}B)")
        }
        val totalSize = 16 + payload.size
        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(command)
        buf.putInt(totalSize)
        buf.putInt(command xor totalSize)
        buf.putInt(identifier)
        if (payload.isNotEmpty()) buf.put(payload)
        return buf.array()
    }

    fun encodeControlJson(command: Int, json: String?, identifier: Int = 0): ByteArray {
        val bytes = json?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
        return encodeControl(command, identifier, bytes)
    }

    fun readControl(input: InputStream): ControlFrame {
        val head = readExact(input, 16)
        val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val command = bb.int
        val length = bb.int
        val check = bb.int
        val identifier = bb.int
        if (length < 16 || length > MAX_CONTROL_LENGTH || check != (command xor length)) {
            throw IOException("极核 PXC 控制帧长度或异或校验错误 (cmd=0x${Integer.toHexString(command)}, len=$length)")
        }
        val payload = readExact(input, length - 16)
        return ControlFrame(command = command, identifier = identifier, payload = payload)
    }

    /** Empty identifier-preserving ack for optional MotoPlay extension notifications. */
    fun extensionAckReply(request: ControlFrame): ByteArray? = when (request.command) {
        0x103b0, 0x103a0, 0x10470, 0x104a0, 0x10020 ->
            encodeControl(request.command + 1, request.identifier)
        else -> null
    }

    /** 8-byte little-endian header: `[uint16 command, uint16 payloadLength, uint32 token]` + payload. */
    fun encodeAuxiliary(command: Int, token: Int = 0, payload: ByteArray = ByteArray(0)): ByteArray {
        if (payload.size > MAX_AUXILIARY_PAYLOAD) {
            throw IOException("极核媒体控制帧过长 (${payload.size}B)")
        }
        val bb = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(command.toShort())
        bb.putShort(payload.size.toShort())
        bb.putInt(token)
        if (payload.isNotEmpty()) bb.put(payload)
        return bb.array()
    }

    fun readAuxiliary(input: InputStream): AuxiliaryFrame {
        val head = readExact(input, 8)
        val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val command = bb.short.toInt() and 0xFFFF
        val length = bb.short.toInt() and 0xFFFF
        val token = bb.int
        if (length > MAX_AUXILIARY_PAYLOAD) {
            throw IOException("极核媒体控制载荷过长 (${length}B)")
        }
        val payload = readExact(input, length)
        return AuxiliaryFrame(command = command, token = token, payload = payload)
    }

    /** 8-byte media configuration reply (`0x11`): `uint32LE(2 = H.264) + uint16LE(width) + uint16LE(height)`. */
    fun encodeMediaConfiguration(size: ZeehoFrameSize): ByteArray =
        ByteBuffer.allocate(8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(2)
            .putShort(size.width.toShort())
            .putShort(size.height.toShort())
            .array()

    /** Pull-mode H.264 frame packet: optional 8 zero bytes on the first frame + `uint32LE(len)` + `annexB`. */
    fun encodeH264Frame(annexB: ByteArray, includePrefix: Boolean): ByteArray {
        if (annexB.size <= 4 || annexB.size > MAX_VIDEO_FRAME_BYTES ||
            annexB[0].toInt() != 0 || annexB[1].toInt() != 0 || annexB[2].toInt() != 0 || annexB[3].toInt() != 1
        ) {
            throw IOException("极核 H.264 Annex-B 帧无效或过长 (${annexB.size}B)")
        }
        val prefixLen = if (includePrefix) 8 else 0
        val bb = ByteBuffer.allocate(prefixLen + 4 + annexB.size).order(ByteOrder.LITTLE_ENDIAN)
        if (includePrefix) bb.putLong(0L)
        bb.putInt(annexB.size)
        bb.put(annexB)
        return bb.array()
    }

    fun isPullFrameRequest(frame: AuxiliaryFrame): Boolean =
        frame.command == 0x0072 && frame.payload.isEmpty()

    fun payloadStringTrimmingNul(payload: ByteArray): String {
        var end = payload.size
        while (end > 0 && payload[end - 1].toInt() == 0) end--
        return String(payload, 0, end, StandardCharsets.UTF_8)
    }
}

/** Pure JVM IPv4 subnet candidate generator for ZEEHO TCP 10930 auto-discovery. */
object ZeehoPxcDiscovery {
    fun candidates(
        localIp: String,
        prefixLength: Int = 24,
        preferredIp: String? = null,
        previousIp: String? = null
    ): List<String> {
        val ip = ipv4ToLong(localIp) ?: return emptyList()
        if (prefixLength !in 1..30) return emptyList()
        val mask = (0xFFFF_FFFFL shl (32 - prefixLength)) and 0xFFFF_FFFFL
        val hostMask = mask.inv() and 0xFFFF_FFFFL
        val network = ip and mask
        val broadcast = network or hostMask
        val scanMask = maxOf(mask, 0xFFFF_FF00L)
        val scanNetwork = ip and scanMask
        val scanBroadcast = scanNetwork or (scanMask.inv() and 0xFFFF_FFFFL)
        val first = if (hostMask == 1L) network else network + 1L
        val last = if (hostMask == 1L) broadcast else broadcast - 1L

        val ordered = ArrayList<Long>(256)
        val seen = HashSet<Long>(256)
        fun add(cand: Long) {
            if (cand in first..last && cand != ip && seen.add(cand)) {
                ordered.add(cand)
            }
        }

        preferredIp?.let { ipv4ToLong(it) }?.let { add(it) }
        previousIp?.let { ipv4ToLong(it) }?.let { add(it) }
        add(first)
        add(scanNetwork + 1L)
        if (scanBroadcast > scanNetwork) add(scanBroadcast - 1L)
        add(last)

        val scanFirst = if (hostMask == 1L) scanNetwork else scanNetwork + 1L
        val scanLast = if (hostMask == 1L) scanBroadcast else scanBroadcast - 1L
        var c = scanFirst
        while (c <= scanLast) {
            add(c)
            c += 1L
        }
        return ordered.map { longToIpv4(it) }
    }

    fun isSameSubnet(ipA: String, ipB: String, prefixLength: Int = 24): Boolean {
        val a = ipv4ToLong(ipA) ?: return false
        val b = ipv4ToLong(ipB) ?: return false
        if (prefixLength !in 1..30) return false
        val mask = (0xFFFF_FFFFL shl (32 - prefixLength)) and 0xFFFF_FFFFL
        return (a and mask) == (b and mask)
    }

    fun ipv4ToLong(ip: String): Long? {
        val parts = ip.trim().split(".")
        if (parts.size != 4) return null
        var acc = 0L
        for (p in parts) {
            if (p.isEmpty() || !p.all { it in '0'..'9' }) return null
            val v = p.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            acc = (acc shl 8) or v.toLong()
        }
        return acc
    }

    fun longToIpv4(v: Long): String =
        "${(v shr 24) and 0xFF}.${(v shr 16) and 0xFF}.${(v shr 8) and 0xFF}.${v and 0xFF}"
}
