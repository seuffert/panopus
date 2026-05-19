package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/** Type-safe representation of the Opus signal type hint. */
public enum OpusSignal {

    /** Let the encoder decide based on the input. */
    AUTO(OpusLib.OPUS_AUTO()),
    VOICE(OpusLib.OPUS_SIGNAL_VOICE()),
    MUSIC(OpusLib.OPUS_SIGNAL_MUSIC());

    private final int value;

    OpusSignal(int value) {
        this.value = value;
    }

    public int value() {
        return value;
    }

    public static OpusSignal fromValue(int value) {
        for (OpusSignal s : values()) {
            if (s.value == value)
                return s;
        }
        throw new OpusException("Unknown signal value: " + value, value);
    }
}
