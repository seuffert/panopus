package org.seuffert.panopus;

/**
 * The parsed contents of a multi-frame Opus packet, as returned by
 * {@link OpusPacket#parse}.
 *
 * <p>
 * Each element of {@code frames} is a copy of one frame's encoded bytes.
 * The {@code toc} byte encodes the mode, bandwidth, and frame count as
 * specified
 * in RFC 6716 §3.1.
 *
 * @param toc           TOC (table-of-contents) byte from the packet header
 * @param frames        individual frame payloads extracted from the packet
 * @param payloadOffset byte offset within the original packet where the first
 *                      frame begins
 */
public record ParsedPacket(byte toc, byte[][] frames, int payloadOffset) {

    /**
     * Returns the number of Opus frames in this packet (equivalent to
     * {@code frames().length}).
     *
     * @return the number of frames
     */
    public int nbFrames() {
        return frames.length;
    }
}
