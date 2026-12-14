package io.github.ahmetdurmus1218.jarvis.android

import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.OutputStream

/**
 * MP3 on the phone (D100): the pure-Java LAME port jump3r, wired as its own LameEncoder does but without
 * the two classes that need javax.sound (absent on Android). PCM in (16-bit, interleaved), MP3 frames out.
 */
class Mp3Encoder(private val rate: Int, private val channels: Int, bitrate: Int = 192, private val out: OutputStream) : AutoCloseable {
    private val lame = Lame()
    private val gfp: LameGlobalFlags
    private val buf = ByteArray(1 shl 16)

    init {
        require(channels == 1 || channels == 2)
        val ga = GainAnalysis(); val bs = BitStream(); val p = Presets(); val qupvt = QuantizePVT(); val qu = Quantize()
        val vbr = VBRTag(); val ver = Version(); val id3 = ID3Tag(); val rv = Reservoir(); val tak = Takehiro()
        val mpg = MPGLib(); val intf = Interface(); val common = Common()
        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        p.setModules(lame)
        qu.setModules(bs, rv, qupvt, tak)
        qupvt.setModules(tak, rv, lame.enc.psy)
        rv.setModules(bs)
        tak.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)
        gfp = lame.lame_init()
        gfp.num_channels = channels
        gfp.in_samplerate = rate
        gfp.mode = if (channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        gfp.VBR = VbrMode.vbr_off
        gfp.brate = bitrate
        gfp.quality = 5
        id3.id3tag_init(gfp)
        gfp.write_id3tag_automatic = false
        gfp.findReplayGain = false
        check(lame.lame_init_params(gfp) >= 0) { "MP3 kodlayıcı açılamadı" }
    }

    /** [pcm]: [frames] 16-bit samples per channel, interleaved. */
    fun write(pcm: ShortArray, frames: Int) {
        var at = 0
        while (at < frames) {
            val n = minOf(4096, frames - at)
            val l = IntArray(n); val r = IntArray(n)
            for (i in 0 until n) {
                val f = (at + i) * channels
                l[i] = pcm[f].toInt() shl 16
                r[i] = (if (channels == 2) pcm[f + 1] else pcm[f]).toInt() shl 16
            }
            val bytes = lame.lame_encode_buffer_int(gfp, l, r, n, buf, 0, buf.size)
            check(bytes >= 0) { "MP3 kodlama hatası ($bytes)" }
            out.write(buf, 0, bytes)
            at += n
        }
    }

    override fun close() {
        val bytes = lame.lame_encode_flush(gfp, buf, 0, buf.size)
        if (bytes > 0) out.write(buf, 0, bytes)
        lame.lame_close(gfp)
        out.flush()
    }
}
