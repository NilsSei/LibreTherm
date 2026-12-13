package com.magnity.viewer.media

import com.magnity.desktop.MgtFile
import com.magnity.desktop.MgtWriter
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The .mgt format: what the phone writes the desktop reads and back, to 0.01 °C. */
class MgtFormatTest {
    private val w = 160
    private val h = 120
    private fun frame(k: Int) = FloatArray(w * h) { 20f + k * 0.37f + (it % w) * 0.013f - (it / w) * 0.021f }

    private fun tmp(): File = Files.createTempFile("mgt", ".mgt").toFile().also { it.deleteOnExit() }

    @Test
    fun phoneSinkToDesktopReader() {
        val f = tmp()
        RandomAccessFile(f, "rw").use { raf ->
            val sink = MgtFormat.Sink(raf.channel, w, h, 0.95f, startedAt = 1_700_000_000_000L)
            for (k in 0 until 5) sink.add(frame(k), atMs = 1_700_000_000_000L + k * 125L)
            sink.finish()
        }
        MgtFile(f).use { r ->
            assertEquals(w, r.width); assertEquals(h, r.height); assertEquals(5, r.frameCount)
            assertEquals(0.95f, r.emissivity); assertEquals(1_700_000_000_000L, r.startEpochMs)
            for (k in 0 until 5) {
                val got = r.frame(k)
                assertEquals(k * 125L, got.tMs)
                val want = frame(k)
                for (i in want.indices) assertEquals(want[i], got.temps[i], 0.0051f)
            }
        }
        val head = f.readBytes().copyOfRange(0, 6)
        assertEquals("MAGT", String(head, 0, 4, Charsets.US_ASCII))
        assertEquals(MgtFormat.VERSION, (head[4].toInt() and 0xff) or ((head[5].toInt() and 0xff) shl 8))
        assertEquals(MgtFormat.HEADER + 5L * MgtFormat.frameStride(w, h), f.length())
    }

    @Test
    fun desktopWriterToPhoneReader() {
        val f = tmp()
        MgtWriter(f, w, h, 0.98f).use { wr -> for (k in 0 until 3) wr.add(frame(k)) }
        RandomAccessFile(f, "r").use { raf ->
            val r = MgtFormat.Reader(raf.channel)
            assertEquals(3, r.frameCount); assertEquals(0.98f, r.emissivity)
            val want = frame(2)
            val got = r.frame(2).temps
            for (i in want.indices) assertEquals(want[i], got[i], 0.0051f)
        }
    }

    @Test
    fun cutRecordingStillOpens() {
        val f = tmp()
        RandomAccessFile(f, "rw").use { raf ->
            val sink = MgtFormat.Sink(raf.channel, w, h, 0.95f)
            for (k in 0 until 4) sink.add(frame(k))
            // no finish(): the count in the header stays 0, as after a crash
        }
        RandomAccessFile(f, "rw").use { it.setLength(it.length() - 100) }     // and a cut last frame
        MgtFile(f).use { r -> assertTrue(r.frameCount in 3..4, "frames ${r.frameCount}") }
    }

    @Test
    fun rangeIsSigned16BitCentidegrees() {
        // a known limit of format v1: −327.68 … 327.67 °C (a Tiny / HIK low gain reaches 550)
        val f = tmp()
        RandomAccessFile(f, "rw").use { raf ->
            MgtFormat.Sink(raf.channel, 2, 1, 1f).apply { add(floatArrayOf(-40f, 450f)); finish() }
        }
        MgtFile(f).use { r ->
            val t = r.frame(0).temps
            assertEquals(-40f, t[0], 0.0051f)
            assertEquals(327.67f, t[1], 0.0051f)
        }
    }
}
