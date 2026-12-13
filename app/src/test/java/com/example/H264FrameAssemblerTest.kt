package com.example

import com.example.network.AnnexBNalParser
import com.example.network.H264FrameAssembler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

/**
 * Feeds real ffmpeg H.264 output through the app's parser and frame assembler, in random TCP-like
 * chunks, and checks the decoder would get the SPS/PPS once and every frame whole, keyframe first.
 */
class H264FrameAssemblerTest {

    private fun encode(frames: Int, x264Params: String): ByteArray? {
        if (ProcessBuilder("sh", "-c", "command -v ffmpeg").start().waitFor() != 0) return null
        val dir = Files.createTempDirectory("h264_asm_").toFile()
        try {
            val out = File(dir, "clip.h264")
            val proc = ProcessBuilder(
                "ffmpeg", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "testsrc2=size=640x360:rate=30",
                "-frames:v", frames.toString(),
                "-c:v", "libx264", "-preset", "veryfast", "-tune", "zerolatency",
                "-profile:v", "high", "-bf", "0", "-g", "10",
                "-x264-params", x264Params,
                "-f", "h264", out.absolutePath
            ).redirectErrorStream(true).start()
            assertEquals("ffmpeg failed: " + proc.inputStream.bufferedReader().readText(), 0, proc.waitFor())
            return out.readBytes()
        } finally {
            dir.deleteRecursively()
        }
    }

    private data class Result(val configs: Int, val frames: List<Pair<Int, Boolean>>)

    private fun assemble(stream: ByteArray, seed: Int): Result {
        var configs = 0
        val frames = mutableListOf<Pair<Int, Boolean>>()
        val assembler = H264FrameAssembler(
            onConfig = { sps, pps ->
                configs++
                assertEquals(7, sps[4].toInt() and 0x1F)
                assertEquals(8, pps[4].toInt() and 0x1F)
            },
            onFrame = { bytes, isKey -> frames += bytes.size to isKey }
        )
        val parser = AnnexBNalParser()
        val rnd = Random(seed)
        var pos = 0
        while (pos < stream.size) {
            val n = minOf(stream.size - pos, 1 + rnd.nextInt(9000))
            val chunk = stream.copyOfRange(pos, pos + n)
            parser.feed(chunk, n) { data, len, _ -> assembler.onNalUnit(data, len) }
            pos += n
        }
        parser.flush { data, len, _ -> assembler.onNalUnit(data, len) }
        assembler.endFrame()
        return Result(configs, frames)
    }

    @Test
    fun singleSliceStream_givesConfigOnceAndEveryFrameWhole() {
        val stream = encode(30, "repeat-headers=1:annexb=1:bframes=0:scenecut=0:sliced-threads=0:slices=1")
        assumeTrue("needs ffmpeg", stream != null)
        val result = assemble(stream!!, seed = 1)
        assertEquals("SPS/PPS should configure the decoder exactly once", 1, result.configs)
        assertEquals(30, result.frames.size)
        assertTrue("First frame must be a keyframe", result.frames.first().second)
        assertEquals("Keyframe every 10 frames", 3, result.frames.count { it.second })
    }

    @Test
    fun multiSliceStream_keepsSlicesOfOneFrameTogether() {
        val stream = encode(20, "repeat-headers=1:annexb=1:bframes=0:scenecut=0:slices=4")
        assumeTrue("needs ffmpeg", stream != null)
        val result = assemble(stream!!, seed = 7)
        assertEquals(1, result.configs)
        assertEquals("4 slices per frame must become 1 decoder input per frame", 20, result.frames.size)
        assertTrue(result.frames.first().second)
    }
}
