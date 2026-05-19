package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

public enum OpusApplication {

    VOIP(OpusLib.OPUS_APPLICATION_VOIP()),
    AUDIO(OpusLib.OPUS_APPLICATION_AUDIO()),
    RESTRICTED_LOWDELAY(OpusLib.OPUS_APPLICATION_RESTRICTED_LOWDELAY());

    private final int value;

    OpusApplication(int value) {
        this.value = value;
    }

    public int value() {
        return value;
    }

    public static OpusApplication fromValue(int value) {
        for (OpusApplication a : values()) {
            if (a.value == value)
                return a;
        }
        throw new OpusException("Unknown application value: " + value, value);
    }
}
