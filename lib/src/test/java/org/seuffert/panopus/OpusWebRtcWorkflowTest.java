package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Scenario-level tests modelling real WebRTC streaming workflows.
 *
 * <p>Covers: - Multi-frame PLC sequences (burst packet loss) - Decoder state reset between streams
 * - SoftClip post-processing for float PCM pipelines - Multiple standard sample rates used in
 * WebRTC (8 / 16 / 48 kHz) - Gain adjustment at the receiver - Phase-inversion control for
 * mono-compatibility
 */
class OpusWebRtcWorkflowTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    // -------------------------------------------------------------------------
    // Burst packet loss / PLC sequence
    // -------------------------------------------------------------------------

    /**
     * Simulates a typical burst-loss scenario: decode 2 good frames, then conceal 3 consecutive
     * lost frames, then resume normal decode. Each call must yield the expected PCM length.
     */
    @Test
    void plcBurstSequenceProducesConsistentOutput() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            // Two good frames
            for (int i = 0; i < 2; i++) {
                final byte[] pkt = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
                assertEquals(FRAME_SIZE * CHANNELS, dec.decode(pkt, FRAME_SIZE).length);
            }

            // Three consecutive lost frames — PLC
            for (int i = 0; i < 3; i++) {
                assertEquals(FRAME_SIZE * CHANNELS, dec.decodePLC(FRAME_SIZE).length);
            }

            // Resume normal decode
            final byte[] pkt = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, dec.decode(pkt, FRAME_SIZE).length);
        }
    }

    @Test
    void floatPlcBurstSequenceProducesConsistentOutput() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            final byte[] pkt = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
            dec.decodeFloat(pkt, FRAME_SIZE);

            for (int i = 0; i < 3; i++) {
                final float[] pcm = dec.decodeFloatPLC(FRAME_SIZE);
                assertEquals(FRAME_SIZE * CHANNELS, pcm.length);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Decoder reset (ICE restart / mid-session codec reinitialisation)
    // -------------------------------------------------------------------------

    @Test
    void decoderResetThenDecodeSucceeds() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            final byte[] pkt = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
            dec.decode(pkt, FRAME_SIZE);

            dec.reset(); // simulate ICE restart / SSRC change

            final byte[] pkt2 = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, dec.decode(pkt2, FRAME_SIZE).length);
        }
    }

    // -------------------------------------------------------------------------
    // SoftClip (float PCM pipeline — e.g. Web Audio API output)
    // -------------------------------------------------------------------------

    @Test
    void softClipKeepsSamplesInNormalisedRange() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            // Use a loud tone to increase chance of clipping
            final short[] tone = new short[FRAME_SIZE * CHANNELS];
            for (int i = 0; i < tone.length; i++) {
                tone[i] =
                        (short) (Short.MAX_VALUE * Math.sin(2 * Math.PI * 1000 * i / SAMPLE_RATE));
            }
            final byte[] pkt = enc.encode(tone, FRAME_SIZE);

            final float[] pcm = dec.decodeFloat(pkt, FRAME_SIZE);
            final float[] clipped = dec.softClip(pcm, FRAME_SIZE);

            assertSame(pcm, clipped, "softClip should return the same array (in-place)");
            for (final float sample : clipped) {
                assertTrue(
                        sample >= -1.0f && sample <= 1.0f,
                        "Sample out of [-1, 1] after softClip: " + sample);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Multiple sample rates (WebRTC may negotiate 8 / 16 / 48 kHz)
    // -------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {8_000, 16_000, 24_000, 48_000})
    void roundTripAtVariousSampleRates(final int sampleRate) {
        // Frame size scales with sample rate: 20 ms worth of samples
        final int frameSize = sampleRate / 50; // 20 ms
        try (var enc = new OpusEncoder(sampleRate, 1, OpusApplication.VOIP);
                var dec = new OpusDecoder(sampleRate, 1)) {

            final byte[] pkt = enc.encode(new short[frameSize], frameSize);
            final short[] pcm = dec.decode(pkt, frameSize);
            assertEquals(frameSize, pcm.length);
        }
    }

    // -------------------------------------------------------------------------
    // Receiver-side gain (e.g. automatic gain control compensation)
    // -------------------------------------------------------------------------

    @Test
    void gainAdjustmentAffectsDecodedOutput() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var decNormal = new OpusDecoder(SAMPLE_RATE, CHANNELS);
                var decBoosted = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            // Encode a tone so the signal is detectable
            final short[] tone = new short[FRAME_SIZE * CHANNELS];
            for (int i = 0; i < tone.length; i++) {
                tone[i] =
                        (short)
                                (Short.MAX_VALUE
                                        / 4.0
                                        * Math.sin(2 * Math.PI * 440 * i / SAMPLE_RATE));
            }
            final byte[] pkt = enc.encode(tone, FRAME_SIZE);

            decBoosted.setGain(512); // +2 dB in Q8

            final short[] normalPcm = decNormal.decode(pkt, FRAME_SIZE);
            final short[] boostedPcm = decBoosted.decode(pkt, FRAME_SIZE);

            // Verify at least some samples differ due to gain
            boolean differ = false;
            for (int i = 0; i < normalPcm.length; i++) {
                if (normalPcm[i] != boostedPcm[i]) {
                    differ = true;
                    break;
                }
            }
            assertTrue(differ, "Boosted gain should produce different output than 0 dB");
        }
    }

    // -------------------------------------------------------------------------
    // Phase inversion (mono-compatibility for stereo SFU paths)
    // -------------------------------------------------------------------------

    @Test
    void phaseInversionRoundTrips() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            dec.setPhaseInversionDisabled(true);
            assertTrue(dec.isPhaseInversionDisabled());
            dec.setPhaseInversionDisabled(false);
            assertFalse(dec.isPhaseInversionDisabled());
        }
    }

    // -------------------------------------------------------------------------
    // nbSamples query — jitter-buffer pre-allocation
    // -------------------------------------------------------------------------

    @Test
    void decoderNbSamplesMatchesPacketFrameSize() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            final byte[] pkt = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
            assertEquals(
                    FRAME_SIZE,
                    dec.getNbSamples(pkt),
                    "getNbSamples should allow exact output-buffer pre-allocation");
        }
    }
}
