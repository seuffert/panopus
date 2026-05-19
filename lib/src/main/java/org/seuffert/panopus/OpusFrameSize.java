package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/**
 * Type-safe representation of Opus frame duration modes.
 * Used with {@link OpusEncoder#setExpertFrameDuration}.
 */
public enum OpusFrameSize {

    /** Frame size is determined dynamically from the input buffer size. */
    ARG(OpusLib.OPUS_FRAMESIZE_ARG()),
    MS_2_5(OpusLib.OPUS_FRAMESIZE_2_5_MS()),
    MS_5(OpusLib.OPUS_FRAMESIZE_5_MS()),
    MS_10(OpusLib.OPUS_FRAMESIZE_10_MS()),
    MS_20(OpusLib.OPUS_FRAMESIZE_20_MS()),
    MS_40(OpusLib.OPUS_FRAMESIZE_40_MS()),
    MS_60(OpusLib.OPUS_FRAMESIZE_60_MS()),
    MS_80(OpusLib.OPUS_FRAMESIZE_80_MS()),
    MS_100(OpusLib.OPUS_FRAMESIZE_100_MS()),
    MS_120(OpusLib.OPUS_FRAMESIZE_120_MS());

    private final int value;

    OpusFrameSize(int value) {
        this.value = value;
    }

    public int value() {
        return value;
    }

    public static OpusFrameSize fromValue(int value) {
        for (OpusFrameSize f : values()) {
            if (f.value == value)
                return f;
        }
        throw new OpusException("Unknown frame size value: " + value, value);
    }
}
