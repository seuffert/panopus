package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

/**
 * Tests for the Opus repacketizer.
 *
 * <p>In WebRTC / SFU deployments the repacketizer is used to: - Aggregate multiple 20 ms frames
 * into a single larger packet (lower header overhead on good-quality links). - Split a received 60
 * ms packet back into individual 20 ms frames for per-frame jitter-buffer processing or
 * re-forwarding.
 */
class OpusRepacketizerTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private byte[] encodeFrame(final OpusEncoder enc) {
        return enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
    }

    // -------------------------------------------------------------------------
    // Basic lifecycle
    // -------------------------------------------------------------------------

    @Test
    void createRepacketizerSucceeds() {
        try (var rp = new OpusRepacketizer()) {
            assertNotNull(rp);
        }
    }

    @Test
    void freshRepacketizerHasZeroFrames() {
        try (var rp = new OpusRepacketizer()) {
            assertEquals(0, rp.getNbFrames());
        }
    }

    // -------------------------------------------------------------------------
    // Frame aggregation (20 ms × 3 → 60 ms)
    // -------------------------------------------------------------------------

    @Test
    void catThreeFramesCountsCorrectly() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var rp = new OpusRepacketizer()) {

            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));

            assertEquals(3, rp.getNbFrames());
        }
    }

    @Test
    void mergedPacketCanBeDecoded() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var rp = new OpusRepacketizer();
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            final byte[] merged = rp.out();

            // merged packet covers 3 × 20 ms = 60 ms = 2880 samples per channel
            final int totalFrameSize = FRAME_SIZE * 3;
            final short[] pcm = dec.decode(merged, totalFrameSize);
            assertEquals(totalFrameSize * CHANNELS, pcm.length);
        }
    }

    @Test
    void mergedPacketReportsThreeFrames() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var rp = new OpusRepacketizer()) {

            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            final byte[] merged = rp.out();

            assertEquals(3, OpusPacket.getNbFrames(merged));
        }
    }

    @Test
    void outResetsFrameCount() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var rp = new OpusRepacketizer()) {

            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            rp.out();

            assertEquals(
                    0, rp.getNbFrames(), "out() should reset the repacketizer so it can be reused");
        }
    }

    // -------------------------------------------------------------------------
    // Frame splitting via outRange (60 ms → 3 × 20 ms)
    // -------------------------------------------------------------------------

    @Test
    void splitMergedPacketIntoThreeFrames() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var rp = new OpusRepacketizer();
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            // Do not call out() — keep frames so outRange can extract sub-ranges

            final byte[] f0 = rp.outRange(0, 1);
            final byte[] f1 = rp.outRange(1, 2);
            final byte[] f2 = rp.outRange(2, 3);

            for (final byte[] frame : new byte[][] {f0, f1, f2}) {
                assertEquals(1, OpusPacket.getNbFrames(frame));
                assertEquals(FRAME_SIZE, OpusPacket.getNbSamples(frame, SAMPLE_RATE));

                final short[] pcm = dec.decode(frame, FRAME_SIZE);
                assertEquals(FRAME_SIZE * CHANNELS, pcm.length);
            }
        }
    }

    @Test
    void repacketizerCanBeReusedAfterOut() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var rp = new OpusRepacketizer()) {

            // First batch
            rp.cat(encodeFrame(enc));
            rp.cat(encodeFrame(enc));
            final byte[] first = rp.out();
            assertEquals(2, OpusPacket.getNbFrames(first));

            // Second batch — repacketizer must behave as if freshly created
            rp.cat(encodeFrame(enc));
            final byte[] second = rp.out();
            assertEquals(1, OpusPacket.getNbFrames(second));
        }
    }
}
