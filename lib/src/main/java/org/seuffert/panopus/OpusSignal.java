package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/** Type-safe representation of the Opus signal type hint. */
public enum OpusSignal {

    /** Let the encoder decide based on the input. */
    AUTO(OpusLib.OPUS_AUTO()),
    /** Optimise for voice signals. */
    VOICE(OpusLib.OPUS_SIGNAL_VOICE()),
    /** Optimise for music signals. */
    MUSIC(OpusLib.OPUS_SIGNAL_MUSIC());

    private final int value;

    OpusSignal(final int value) {
        this.value = value;
    }

    /**
     * Returns the native integer constant for this signal type.
     *
     * @return the native Opus signal constant
     */
    public int value() {
        return value;
    }

    /**
     * Returns the {@code OpusSignal} for the given native constant.
     *
     * @param value the native Opus signal constant
     * @return the corresponding {@code OpusSignal}
     * @throws OpusException if {@code value} does not match any known constant
     */
    public static OpusSignal fromValue(final int value) {
        for (final OpusSignal s : values()) {
            if (s.value == value) {
                return s;
            }
        }
        throw new OpusException("Unknown signal value: " + value, value);
    }
}
