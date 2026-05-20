package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Tests for OpusPacket static utilities beyond basic inspection.
 *
 * <p>Covers padding (used by SRTP padding mode), unpacking, multi-frame parsing (needed by SFU
 * forwarding paths), and per-frame sample counting.
 */
class OpusPacketManipulationTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960;

    private static byte[] packet;

    @BeforeAll
    static void encodePacket() {
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO)) {
            packet = enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE);
        }
    }

    // -------------------------------------------------------------------------
    // Padding / unpadding (used by SRTP / RTP padding mode)
    // -------------------------------------------------------------------------

    @Test
    void paddedPacketIsLonger() {
        final int targetLen = packet.length + 16;
        final byte[] padded = OpusPacket.pad(packet, targetLen);
        assertEquals(targetLen, padded.length);
    }

    @Test
    void unpaddingRestoresOriginalLength() {
        final int targetLen = packet.length + 16;
        final byte[] padded = OpusPacket.pad(packet, targetLen);
        final byte[] unpadded = OpusPacket.unpad(padded);
        assertEquals(packet.length, unpadded.length);
    }

    @Test
    void paddedPacketCanStillBeDecoded() {
        final byte[] padded = OpusPacket.pad(packet, packet.length + 8);
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            final short[] pcm = dec.decode(padded, FRAME_SIZE);
            assertEquals(FRAME_SIZE * CHANNELS, pcm.length);
        }
    }

    @Test
    void padToSameLengthIsNoOp() {
        final byte[] padded = OpusPacket.pad(packet, packet.length);
        assertEquals(packet.length, padded.length);
    }

    // -------------------------------------------------------------------------
    // getSamplesPerFrame — TOC-byte inspection without a decoder
    // -------------------------------------------------------------------------

    @Test
    void samplesPerFrameMatchesFrameSize() {
        final int spf = OpusPacket.getSamplesPerFrame(packet, SAMPLE_RATE);
        assertEquals(FRAME_SIZE, spf);
    }

    // -------------------------------------------------------------------------
    // hasLbrr — non-FEC packet
    // -------------------------------------------------------------------------

    @Test
    void regularPacketDoesNotHaveLbrr() {
        // Packet encoded without FEC should not carry LBRR data
        assertFalse(OpusPacket.hasLbrr(packet));
    }

    // -------------------------------------------------------------------------
    // parse — low-level packet structure
    // -------------------------------------------------------------------------

    @Test
    void parsedSingleFramePacketHasOneFrame() {
        final ParsedPacket parsed = OpusPacket.parse(packet);
        assertEquals(1, parsed.frames().length);
    }

    @Test
    void parsedFrameBytesAreNonEmpty() {
        final ParsedPacket parsed = OpusPacket.parse(packet);
        assertTrue(parsed.frames()[0].length > 0);
    }

    @Test
    void parsedMultiFramePacketHasCorrectFrameCount() {
        // Build a 3-frame (60 ms) packet via the repacketizer
        try (var enc = new OpusEncoder(SAMPLE_RATE, CHANNELS, OpusApplication.AUDIO);
                var rp = new OpusRepacketizer()) {
            for (int i = 0; i < 3; i++) {
                rp.cat(enc.encode(new short[FRAME_SIZE * CHANNELS], FRAME_SIZE));
            }
            final byte[] merged = rp.out();
            final ParsedPacket parsed = OpusPacket.parse(merged);
            assertEquals(3, parsed.frames().length);
        }
    }
}
