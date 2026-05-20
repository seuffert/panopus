package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class OpusEncoderTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    @Test
    void createEncoderSucceeds() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            assertNotNull(enc);
        }
    }

    @Test
    void createEncoderWithInvalidSampleRateThrows() {
        assertThrows(
                OpusException.class,
                () -> new OpusEncoder(99_999, CHANNELS, OpusApplication.AUDIO).close());
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void createEncoderNullApplicationThrows() {
        assertThrows(
                NullPointerException.class,
                () -> new OpusEncoder(SAMPLE_RATE, CHANNELS, null).close());
    }

    @Test
    void getApplicationReturnsConstructorValue() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP)) {
            assertEquals(OpusApplication.VOIP, enc.getApplication());
        }
    }

    @Test
    void setApplicationRoundTrips() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            enc.setApplication(OpusApplication.VOIP);
            assertEquals(OpusApplication.VOIP, enc.getApplication());
        }
    }

    @Test
    void setBitrateRoundTrips() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            enc.setBitrate(64_000);
            assertEquals(64_000, enc.getBitrate());
        }
    }

    @Test
    void setComplexityRoundTrips() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            enc.setComplexity(5);
            assertEquals(5, enc.getComplexity());
        }
    }

    @Test
    void setVbrRoundTrips() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            enc.setVbr(false);
            assertFalse(enc.isVbr());
            enc.setVbr(true);
            assertTrue(enc.isVbr());
        }
    }

    @Test
    void setInbandFecRoundTrips() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            enc.setInbandFec(true);
            assertTrue(enc.isInbandFec());
            enc.setInbandFec(false);
            assertFalse(enc.isInbandFec());
        }
    }

    @Test
    void setSignalRoundTrips() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            enc.setSignal(OpusSignal.VOICE);
            assertEquals(OpusSignal.VOICE, enc.getSignal());
            enc.setSignal(OpusSignal.MUSIC);
            assertEquals(OpusSignal.MUSIC, enc.getSignal());
        }
    }

    @Test
    void setDtxRoundTrips() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            enc.setDtx(true);
            assertTrue(enc.isDtx());
        }
    }

    @Test
    void encodeSilenceProducesNonEmptyPacket() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final byte[] packet = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
            assertNotNull(packet);
            assertTrue(packet.length > 0);
            assertTrue(packet.length <= OpusEncoder.MAX_PACKET_BYTES);
        }
    }

    @Test
    void encodeFloatSilenceProducesNonEmptyPacket() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final byte[] packet = enc.encodeFloat(new float[FRAME_SIZE * CHANNELS], FRAME_SIZE);
            assertNotNull(packet);
            assertTrue(packet.length > 0);
        }
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void encodeNullPcmThrows() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            assertThrows(NullPointerException.class, () -> enc.encode(null, FRAME_SIZE));
        }
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void encodeFloatNullPcmThrows() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            assertThrows(NullPointerException.class, () -> enc.encodeFloat(null, FRAME_SIZE));
        }
    }

    @Test
    void consecutiveEncodeCallsReturnIndependentPackets() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final short[] silence = new short[FRAME_SIZE * CHANNELS];
            final byte[] first = enc.encode(silence, FRAME_SIZE);
            final byte[] snapshot = Arrays.copyOf(first, first.length);

            // Second encode reuses the internal nativePacketBuf.
            enc.encode(silence, FRAME_SIZE);

            // The first returned byte[] is a heap copy; it must be unaffected.
            assertArrayEquals(snapshot, first);
        }
    }

    @Test
    void consecutiveEncodeCallsWithDifferentInputsProduceDistinctPackets() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            final byte[] silencePacket = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);

            final short[] tone = new short[FRAME_SIZE * CHANNELS];
            for (int i = 0; i < tone.length; i++) {
                tone[i] =
                        (short)
                                (Short.MAX_VALUE
                                        * 0.5
                                        * Math.sin(2 * Math.PI * 440.0 * i / SAMPLE_RATE));
            }
            final byte[] tonePacket = enc.encode(tone, FRAME_SIZE);

            // Verifies that nativePcmShortBuf.copyFrom actually refreshes the buffer content.
            assertFalse(
                    Arrays.equals(silencePacket, tonePacket),
                    "Silence and a loud tone must encode to distinct packets");
        }
    }
}
