package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OpusRoundTripTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    @Test
    void stereoShortRoundTripProducesCorrectLength() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, 2, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, 2)) {
            final byte[] packet = enc.encode(new short[FRAME_SIZE * 2], FRAME_SIZE);
            final short[] pcm = dec.decode(packet, FRAME_SIZE);
            assertEquals(FRAME_SIZE * 2, pcm.length);
        }
    }

    @Test
    void stereoFloatRoundTripProducesCorrectLength() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, 2, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, 2)) {
            final byte[] packet = enc.encodeFloat(new float[FRAME_SIZE * 2], FRAME_SIZE);
            final float[] pcm = dec.decodeFloat(packet, FRAME_SIZE);
            assertEquals(FRAME_SIZE * 2, pcm.length);
        }
    }

    @Test
    void monoRoundTripProducesCorrectLength() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, 1, OpusApplication.VOIP);
                var dec = new OpusDecoder(SAMPLE_RATE, 1)) {
            final byte[] packet = enc.encode(new short[FRAME_SIZE], FRAME_SIZE);
            final short[] pcm = dec.decode(packet, FRAME_SIZE);
            assertEquals(FRAME_SIZE, pcm.length);
        }
    }

    @Test
    void decodedSamplesForSilenceAreNearZero() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, 1, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, 1)) {
            final byte[] packet = enc.encode(new short[FRAME_SIZE], FRAME_SIZE);
            final short[] pcm = dec.decode(packet, FRAME_SIZE);
            double rms = 0;
            for (final short s : pcm) {
                rms += (double) s * s;
            }
            rms = Math.sqrt(rms / pcm.length);
            // Opus introduces a tiny amount of noise even for silence; RMS must be very
            // small
            assertTrue(rms < 100, "RMS of decoded silence too high: " + rms);
        }
    }

    @Test
    void cbr64kbpsRoundTripSucceeds() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, 2, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, 2)) {
            enc.setBitrate(64_000);
            enc.setVbr(false);
            final byte[] packet = enc.encode(new short[FRAME_SIZE * 2], FRAME_SIZE);
            final short[] pcm = dec.decode(packet, FRAME_SIZE);
            assertEquals(FRAME_SIZE * 2, pcm.length);
        }
    }
}
