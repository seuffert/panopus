package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OpusDecoderTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    private static byte[] encodedPacket;

    @BeforeAll
    static void encodeReferencePacket() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            encodedPacket = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
        }
    }

    @Test
    void createDecoderSucceeds() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertNotNull(dec);
        }
    }

    @Test
    void createDecoderWithInvalidSampleRateThrows() {
        assertThrows(OpusException.class, () -> new OpusDecoder(99_999, CHANNELS).close());
    }

    @Test
    void getSampleRateReturnsConstructorValue() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertEquals(SAMPLE_RATE, dec.getSampleRate());
        }
    }

    @Test
    void getChannelsReturnsConstructorValue() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertEquals(CHANNELS, dec.getChannels());
        }
    }

    @Test
    void decodeProducesCorrectNumberOfSamples() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final short[] pcm = dec.decode(encodedPacket, FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, pcm.length);
        }
    }

    @Test
    void decodeFloatProducesCorrectNumberOfSamples() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final float[] pcm = dec.decodeFloat(encodedPacket, FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, pcm.length);
        }
    }

    @Test
    void decodePlcProducesCorrectNumberOfSamples() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final short[] pcm = dec.decodePLC(FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, pcm.length);
        }
    }

    @Test
    void getLastPacketDurationAfterDecode() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            dec.decode(encodedPacket, FRAME_SIZE);
            assertEquals(FRAME_SIZE, dec.getLastPacketDuration());
        }
    }

    @Test
    void getNbSamplesMatchesFrameSize() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertEquals(FRAME_SIZE, dec.getNbSamples(encodedPacket));
        }
    }

    @Test
    void setGainRoundTrips() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            dec.setGain(256); // +1 dB in Q8 format
            assertEquals(256, dec.getGain());
        }
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void decodeNullThrows() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertThrows(NullPointerException.class, () -> dec.decode(null, FRAME_SIZE));
        }
    }

    @Test
    @SuppressWarnings("NullAway") // intentionally passing null to verify rejection
    void decodeFloatNullThrows() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            assertThrows(NullPointerException.class, () -> dec.decodeFloat(null, FRAME_SIZE));
        }
    }

    @Test
    void consecutiveDecodeCallsReturnIndependentResults() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final short[] first = dec.decode(encodedPacket, FRAME_SIZE);
            final short[] snapshot = Arrays.copyOf(first, first.length);

            // Second decode reuses the internal nativePcmShortBuf.
            dec.decode(encodedPacket, FRAME_SIZE);

            // The first returned short[] is a heap copy; it must be unaffected.
            assertArrayEquals(snapshot, first);
        }
    }
}
