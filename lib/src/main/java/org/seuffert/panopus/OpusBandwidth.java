package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/** Type-safe representation of the Opus bandwidth modes. */
public enum OpusBandwidth {

    /** Let the encoder or decoder choose automatically. */
    AUTO(OpusLib.OPUS_AUTO()),
    NARROWBAND(OpusLib.OPUS_BANDWIDTH_NARROWBAND()),
    MEDIUMBAND(OpusLib.OPUS_BANDWIDTH_MEDIUMBAND()),
    WIDEBAND(OpusLib.OPUS_BANDWIDTH_WIDEBAND()),
    SUPERWIDEBAND(OpusLib.OPUS_BANDWIDTH_SUPERWIDEBAND()),
    FULLBAND(OpusLib.OPUS_BANDWIDTH_FULLBAND());

    private final int value;

    OpusBandwidth(int value) {
        this.value = value;
    }

    public int value() {
        return value;
    }

    public static OpusBandwidth fromValue(int value) {
        for (OpusBandwidth b : values()) {
            if (b.value == value)
                return b;
        }
        throw new OpusException("Unknown bandwidth value: " + value, value);
    }
}
