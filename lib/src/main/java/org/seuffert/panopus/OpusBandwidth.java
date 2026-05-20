package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/** Type-safe representation of the Opus bandwidth modes. */
public enum OpusBandwidth {

    /** Let the encoder or decoder choose automatically. */
    AUTO(OpusLib.OPUS_AUTO()),
    /** Narrowband — 4 kHz audio bandwidth. */
    NARROWBAND(OpusLib.OPUS_BANDWIDTH_NARROWBAND()),
    /** Medium-band — 6 kHz audio bandwidth. */
    MEDIUMBAND(OpusLib.OPUS_BANDWIDTH_MEDIUMBAND()),
    /** Wideband — 8 kHz audio bandwidth. */
    WIDEBAND(OpusLib.OPUS_BANDWIDTH_WIDEBAND()),
    /** Super-wideband — 12 kHz audio bandwidth. */
    SUPERWIDEBAND(OpusLib.OPUS_BANDWIDTH_SUPERWIDEBAND()),
    /** Fullband — 20 kHz audio bandwidth. */
    FULLBAND(OpusLib.OPUS_BANDWIDTH_FULLBAND());

    private final int value;

    OpusBandwidth(final int value) {
        this.value = value;
    }

    /**
     * Returns the native integer constant for this bandwidth mode.
     *
     * @return the native Opus bandwidth constant
     */
    public int value() {
        return value;
    }

    /**
     * Returns the {@code OpusBandwidth} for the given native constant.
     *
     * @param value the native Opus bandwidth constant
     * @return the corresponding {@code OpusBandwidth}
     * @throws OpusException if {@code value} does not match any known constant
     */
    public static OpusBandwidth fromValue(final int value) {
        for (final OpusBandwidth b : values()) {
            if (b.value == value) {
                return b;
            }
        }
        throw new OpusException("Unknown bandwidth value: " + value, value);
    }
}
