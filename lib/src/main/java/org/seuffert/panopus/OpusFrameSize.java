package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/**
 * Type-safe representation of Opus frame duration modes. Used with {@link
 * OpusEncoder#setExpertFrameDuration}.
 */
public enum OpusFrameSize {

    /** Frame size is determined dynamically from the input buffer size. */
    ARG(OpusLib.OPUS_FRAMESIZE_ARG()),
    /** 2.5 ms frame duration. */
    MS_2_5(OpusLib.OPUS_FRAMESIZE_2_5_MS()),
    /** 5 ms frame duration. */
    MS_5(OpusLib.OPUS_FRAMESIZE_5_MS()),
    /** 10 ms frame duration. */
    MS_10(OpusLib.OPUS_FRAMESIZE_10_MS()),
    /** 20 ms frame duration (most common for VoIP). */
    MS_20(OpusLib.OPUS_FRAMESIZE_20_MS()),
    /** 40 ms frame duration. */
    MS_40(OpusLib.OPUS_FRAMESIZE_40_MS()),
    /** 60 ms frame duration. */
    MS_60(OpusLib.OPUS_FRAMESIZE_60_MS()),
    /** 80 ms frame duration. */
    MS_80(OpusLib.OPUS_FRAMESIZE_80_MS()),
    /** 100 ms frame duration. */
    MS_100(OpusLib.OPUS_FRAMESIZE_100_MS()),
    /** 120 ms frame duration (maximum). */
    MS_120(OpusLib.OPUS_FRAMESIZE_120_MS());

    private final int value;

    OpusFrameSize(final int value) {
        this.value = value;
    }

    /**
     * Returns the native integer constant for this frame duration mode.
     *
     * @return the native Opus frame size constant
     */
    public int value() {
        return value;
    }

    /**
     * Returns the {@code OpusFrameSize} for the given native constant.
     *
     * @param value the native Opus frame size constant
     * @return the corresponding {@code OpusFrameSize}
     * @throws OpusException if {@code value} does not match any known constant
     */
    public static OpusFrameSize fromValue(final int value) {
        for (final OpusFrameSize f : values()) {
            if (f.value == value) {
                return f;
            }
        }
        throw new OpusException("Unknown frame size value: " + value, value);
    }
}
