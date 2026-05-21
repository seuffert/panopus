package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies the zero-copy {@link ByteBuffer} overloads on {@link OpusEncoder} and {@link
 * OpusDecoder}.
 */
@SuppressWarnings("PMD.AvoidDuplicateLiterals") // "NullAway" repeated intentionally in annotations
class OpusZeroCopyTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    /** A minimal non-silence PCM frame (silence encodes to a 1-byte DTX packet on some builds). */
    private static short[] silentPcm;

    private static byte[] referencePacket;

    @BeforeAll
    static void buildReferenceData() {
        silentPcm = new short[FRAME_SIZE * CHANNELS];
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            referencePacket = enc.encode(silentPcm, FRAME_SIZE);
        }
    }

    // -------------------------------------------------------------------------
    // Buffer-sizing helpers
    // -------------------------------------------------------------------------

    @Test
    void maxPcmFrameSamplesIsCorrect() {
        assertEquals(5760, OpusDecoder.MAX_PCM_FRAME_SAMPLES);
    }

    @Test
    void getMaxPcmFrameBytesMatchesFormula() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertEquals(
                    OpusDecoder.MAX_PCM_FRAME_SAMPLES * CHANNELS * Short.BYTES,
                    dec.getMaxPcmFrameBytes());
        }
    }

    @Test
    void getMaxPcmFrameFloatBytesMatchesFormula() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertEquals(
                    OpusDecoder.MAX_PCM_FRAME_SAMPLES * CHANNELS * Float.BYTES,
                    dec.getMaxPcmFrameFloatBytes());
        }
    }

    // -------------------------------------------------------------------------
    // OpusEncoder — zero-copy encode
    // -------------------------------------------------------------------------

    @Test
    void encodeZeroCopyProducesNonEmptyPacket() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final ByteBuffer pcmIn = shortArrayToDirectBuffer(silentPcm);
            final ByteBuffer packetOut = ByteBuffer.allocateDirect(OpusEncoder.MAX_PACKET_BYTES);

            final int written = enc.encode(pcmIn, FRAME_SIZE, packetOut);

            assertTrue(written > 0);
        }
    }

    @Test
    void encodeZeroCopyMatchesArrayEncode() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            // Array path
            final byte[] arrayPacket = enc.encode(silentPcm, FRAME_SIZE);

            // Zero-copy path on a fresh encoder (same state after reset)
            enc.reset();
            final ByteBuffer pcmIn = shortArrayToDirectBuffer(silentPcm);
            final ByteBuffer packetOut = ByteBuffer.allocateDirect(OpusEncoder.MAX_PACKET_BYTES);
            final int written = enc.encode(pcmIn, FRAME_SIZE, packetOut);

            final byte[] zeroCopyPacket = new byte[written];
            packetOut.get(0, zeroCopyPacket);
            assertArrayEquals(arrayPacket, zeroCopyPacket);
        }
    }

    @Test
    void encodeFloatZeroCopyProducesNonEmptyPacket() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final ByteBuffer pcmIn = ByteBuffer.allocateDirect(FRAME_SIZE * CHANNELS * Float.BYTES);
            final ByteBuffer packetOut = ByteBuffer.allocateDirect(OpusEncoder.MAX_PACKET_BYTES);

            final int written = enc.encodeFloat(pcmIn, FRAME_SIZE, packetOut);

            assertTrue(written > 0);
        }
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void encodeZeroCopyNullPcmInThrows() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final ByteBuffer packetOut = ByteBuffer.allocateDirect(OpusEncoder.MAX_PACKET_BYTES);
            assertThrows(NullPointerException.class, () -> enc.encode(null, FRAME_SIZE, packetOut));
        }
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void encodeZeroCopyNullPacketOutThrows() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final ByteBuffer pcmIn = shortArrayToDirectBuffer(silentPcm);
            assertThrows(NullPointerException.class, () -> enc.encode(pcmIn, FRAME_SIZE, null));
        }
    }

    @Test
    void encodeZeroCopyHeapBufferThrows() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final ByteBuffer heapPcm = ByteBuffer.allocate(FRAME_SIZE * CHANNELS * Short.BYTES);
            final ByteBuffer packetOut = ByteBuffer.allocateDirect(OpusEncoder.MAX_PACKET_BYTES);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> enc.encode(heapPcm, FRAME_SIZE, packetOut));
        }
    }

    // -------------------------------------------------------------------------
    // OpusDecoder — zero-copy decode (16-bit)
    // -------------------------------------------------------------------------

    @Test
    void decodeZeroCopyProducesCorrectSampleCount() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final ByteBuffer packetIn = packetToDirectBuffer(referencePacket);
            final ByteBuffer pcmOut = ByteBuffer.allocateDirect(dec.getMaxPcmFrameBytes());

            final int samples = dec.decode(packetIn, referencePacket.length, pcmOut, FRAME_SIZE);

            assertEquals(FRAME_SIZE, samples);
        }
    }

    @Test
    void decodeZeroCopyMatchesArrayDecode() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            // Array path
            final short[] arrayPcm = dec.decode(referencePacket, FRAME_SIZE);
            dec.reset();

            // Zero-copy path
            final ByteBuffer packetIn = packetToDirectBuffer(referencePacket);
            final ByteBuffer pcmOut = ByteBuffer.allocateDirect(dec.getMaxPcmFrameBytes());
            final int samples = dec.decode(packetIn, referencePacket.length, pcmOut, FRAME_SIZE);

            final short[] zeroCopyPcm = new short[samples * CHANNELS];
            pcmOut.order(ByteOrder.nativeOrder()).asShortBuffer().get(zeroCopyPcm);
            assertArrayEquals(arrayPcm, zeroCopyPcm);
        }
    }

    // -------------------------------------------------------------------------
    // OpusDecoder — zero-copy decode (float)
    // -------------------------------------------------------------------------

    @Test
    void decodeFloatZeroCopyProducesCorrectSampleCount() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final ByteBuffer packetIn = packetToDirectBuffer(referencePacket);
            final ByteBuffer pcmOut = ByteBuffer.allocateDirect(dec.getMaxPcmFrameFloatBytes());

            final int samples =
                    dec.decodeFloat(packetIn, referencePacket.length, pcmOut, FRAME_SIZE);

            assertEquals(FRAME_SIZE, samples);
        }
    }

    // -------------------------------------------------------------------------
    // OpusDecoder — zero-copy FEC decode
    // -------------------------------------------------------------------------

    @Test
    void decodeWithFecZeroCopyProducesCorrectSampleCount() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            enc.setInbandFec(true);
            enc.setPacketLossPerc(100);
            enc.setBitrate(32_000);

            // Warm up the encoder so FEC data is present
            byte[] nextPacket = enc.encode(silentPcm, FRAME_SIZE);
            for (int i = 0; i < 5; i++) {
                nextPacket = enc.encode(silentPcm, FRAME_SIZE);
            }

            final ByteBuffer packetIn = packetToDirectBuffer(nextPacket);
            final ByteBuffer pcmOut = ByteBuffer.allocateDirect(dec.getMaxPcmFrameBytes());

            final int samples = dec.decodeWithFec(packetIn, nextPacket.length, pcmOut, FRAME_SIZE);

            assertEquals(FRAME_SIZE, samples);
        }
    }

    @Test
    void decodeFloatWithFecZeroCopyProducesCorrectSampleCount() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            enc.setInbandFec(true);
            enc.setPacketLossPerc(100);
            enc.setBitrate(32_000);

            byte[] nextPacket = enc.encode(silentPcm, FRAME_SIZE);
            for (int i = 0; i < 5; i++) {
                nextPacket = enc.encode(silentPcm, FRAME_SIZE);
            }

            final ByteBuffer packetIn = packetToDirectBuffer(nextPacket);
            final ByteBuffer pcmOut = ByteBuffer.allocateDirect(dec.getMaxPcmFrameFloatBytes());

            final int samples =
                    dec.decodeFloatWithFec(packetIn, nextPacket.length, pcmOut, FRAME_SIZE);

            assertEquals(FRAME_SIZE, samples);
        }
    }

    // -------------------------------------------------------------------------
    // Validation — decoder rejects non-direct / null buffers
    // -------------------------------------------------------------------------

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void decodeZeroCopyNullPacketInThrows() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final ByteBuffer pcmOut = ByteBuffer.allocateDirect(dec.getMaxPcmFrameBytes());
            assertThrows(
                    NullPointerException.class,
                    () -> dec.decode(null, referencePacket.length, pcmOut, FRAME_SIZE));
        }
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void decodeZeroCopyNullPcmOutThrows() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final ByteBuffer packetIn = packetToDirectBuffer(referencePacket);
            assertThrows(
                    NullPointerException.class,
                    () -> dec.decode(packetIn, referencePacket.length, null, FRAME_SIZE));
        }
    }

    @Test
    void decodeZeroCopyHeapBufferThrows() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final ByteBuffer heapPacket = ByteBuffer.wrap(referencePacket);
            final ByteBuffer pcmOut = ByteBuffer.allocateDirect(dec.getMaxPcmFrameBytes());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> dec.decode(heapPacket, referencePacket.length, pcmOut, FRAME_SIZE));
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    @SuppressWarnings(
            "PMD.UseVarargs") // array semantics are intentional; varargs would be misleading
    private static ByteBuffer shortArrayToDirectBuffer(final short[] pcm) {
        final ByteBuffer buf =
                ByteBuffer.allocateDirect(pcm.length * Short.BYTES).order(ByteOrder.nativeOrder());
        final ShortBuffer sb = buf.asShortBuffer();
        sb.put(pcm);
        return buf;
    }

    private static ByteBuffer packetToDirectBuffer(final byte[] packet) {
        final ByteBuffer buf = ByteBuffer.allocateDirect(packet.length);
        buf.put(packet);
        buf.flip();
        return buf;
    }
}
