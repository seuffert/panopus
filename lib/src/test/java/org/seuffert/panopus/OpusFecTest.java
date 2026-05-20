package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests for in-band Forward Error Correction (FEC / LBRR).
 *
 * <p>WebRTC streams routinely enable FEC so that a receiver can reconstruct a lost packet from the
 * redundancy embedded in the following packet, rather than relying on silence-only PLC.
 */
class OpusFecTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 1; // VOIP / FEC works best on mono
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    // -------------------------------------------------------------------------
    // Encoder side
    // -------------------------------------------------------------------------

    @Test
    void fecEncoderSettingsRoundTrip() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP)) {
            enc.setInbandFec(true);
            assertTrue(enc.isInbandFec());

            enc.setPacketLossPerc(10);
            assertEquals(10, enc.getPacketLossPerc());
        }
    }

    @Test
    void fecEncodedPacketIsNonEmpty() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP)) {
            enc.setInbandFec(true);
            enc.setPacketLossPerc(20);
            final byte[] packet = enc.encode(new short[FRAME_SIZE], FRAME_SIZE);
            assertNotNull(packet);
            assertTrue(packet.length > 0);
        }
    }

    /**
     * After encoding several frames with FEC + high packet-loss hint, at least one packet should
     * carry LBRR data. (The encoder typically starts embedding LBRR after it has warmed up its
     * internal state.)
     */
    @Test
    void atLeastOnePacketCarriesLbrrData() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP)) {
            enc.setInbandFec(true);
            enc.setPacketLossPerc(100);
            enc.setBitrate(32_000);

            // Provide a non-silence signal so the encoder has something worth protecting
            final short[] tone = new short[FRAME_SIZE];
            for (int i = 0; i < tone.length; i++) {
                tone[i] =
                        (short)
                                (Short.MAX_VALUE
                                        / 2.0
                                        * Math.sin(2 * Math.PI * 440.0 * i / SAMPLE_RATE));
            }

            boolean foundLbrr = false;
            for (int f = 0; f < 10 && !foundLbrr; f++) {
                final byte[] pkt = enc.encode(tone, FRAME_SIZE);
                if (OpusPacket.hasLbrr(pkt)) {
                    foundLbrr = true;
                }
            }
            assertTrue(foundLbrr, "Expected at least one packet to carry LBRR/FEC data");
        }
    }

    // -------------------------------------------------------------------------
    // Decoder side — FEC recovery
    // -------------------------------------------------------------------------

    /**
     * Simulates a lost packet scenario: 1. Encode frame A and frame B with FEC enabled. 2. Frame A
     * is "lost" (never decoded). 3. When frame B arrives, use decodeWithFec to reconstruct frame A.
     * 4. Then decode frame B normally.
     */
    @Test
    void decodeWithFecReconstructsLostFrame() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            enc.setInbandFec(true);
            enc.setPacketLossPerc(100);
            enc.setBitrate(32_000);

            enc.encode(new short[FRAME_SIZE], FRAME_SIZE);
            final byte[] frameB = enc.encode(new short[FRAME_SIZE], FRAME_SIZE);

            // Frame A is lost — recover from FEC embedded in frame B
            final short[] reconstructed = dec.decodeWithFec(frameB, FRAME_SIZE);
            assertEquals(
                    FRAME_SIZE * CHANNELS,
                    reconstructed.length,
                    "FEC recovery should yield exactly one frame of PCM");

            // Now decode frame B itself
            final short[] pcmB = dec.decode(frameB, FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, pcmB.length);
        }
    }

    @Test
    void decodeFloatWithFecReconstructsLostFrame() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP);
                var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            enc.setInbandFec(true);
            enc.setPacketLossPerc(100);
            enc.setBitrate(32_000);

            enc.encode(new short[FRAME_SIZE], FRAME_SIZE); // seed
            final byte[] frameB = enc.encode(new short[FRAME_SIZE], FRAME_SIZE);

            final float[] reconstructed = dec.decodeFloatWithFec(frameB, FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, reconstructed.length);
        }
    }

    /**
     * FEC recovery should produce a better result than pure PLC (or at least a valid result). Both
     * must return the expected number of samples.
     */
    @Test
    void fecRecoveryProducesDifferentOutputThanPurePLC() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.VOIP);
                var decFec = new OpusDecoder(SAMPLE_RATE, CHANNELS);
                var decPlc = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {

            enc.setInbandFec(true);
            enc.setPacketLossPerc(100);
            enc.setBitrate(32_000);

            // Use a non-silence input so the two paths diverge
            final short[] toneFrame = new short[FRAME_SIZE];
            for (int i = 0; i < toneFrame.length; i++) {
                toneFrame[i] =
                        (short)
                                (Short.MAX_VALUE
                                        / 2.0
                                        * Math.sin(2 * Math.PI * 440 * i / SAMPLE_RATE));
            }

            enc.encode(toneFrame, FRAME_SIZE); // seed encoder
            final byte[] frameB = enc.encode(toneFrame, FRAME_SIZE);

            final short[] fecPcm = decFec.decodeWithFec(frameB, FRAME_SIZE);
            final short[] plcPcm = decPlc.decodePLC(FRAME_SIZE);

            assertEquals(fecPcm.length, plcPcm.length);
            // The two concealment strategies should produce different audio
            boolean differ = false;
            for (int i = 0; i < fecPcm.length; i++) {
                if (fecPcm[i] != plcPcm[i]) {
                    differ = true;
                    break;
                }
            }
            assertTrue(differ, "FEC recovery and PLC should produce different PCM output");
        }
    }
}
