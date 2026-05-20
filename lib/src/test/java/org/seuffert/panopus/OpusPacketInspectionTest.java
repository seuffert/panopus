package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OpusPacketInspectionTest {

    private static final int SAMPLE_RATE = 48_000;
    // private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    private static byte[] stereoPacket;
    private static byte[] monoPacket;

    @BeforeAll
    static void encodePackets() {
        try (var stereoEnc = new OpusEncoder(SAMPLE_RATE, 2, OpusApplication.AUDIO);
                var monoEnc = new OpusEncoder(SAMPLE_RATE, 1, OpusApplication.VOIP)) {
            stereoPacket = stereoEnc.encode(new short[FRAME_SIZE * 2], FRAME_SIZE);
            monoPacket = monoEnc.encode(new short[FRAME_SIZE], FRAME_SIZE);
        }
    }

    @Test
    void stereoPacketReportsTwoChannels() {
        assertEquals(2, OpusPacket.getNbChannels(stereoPacket));
    }

    @Test
    void monoPacketReportsOneChannel() {
        assertEquals(1, OpusPacket.getNbChannels(monoPacket));
    }

    @Test
    void singleFramePacketReportsOneFrame() {
        assertEquals(1, OpusPacket.getNbFrames(stereoPacket));
    }

    @Test
    void nbSamplesMatchesEncoderFrameSize() {
        assertEquals(FRAME_SIZE, OpusPacket.getNbSamples(stereoPacket, SAMPLE_RATE));
    }

    @Test
    void getBandwidthReturnsConcreteValue() {
        final OpusBandwidth bw = OpusPacket.getBandwidth(stereoPacket);
        assertNotNull(bw);
        // A real packet always has a concrete bandwidth (not AUTO)
        assertNotEquals(OpusBandwidth.AUTO, bw);
    }
}
