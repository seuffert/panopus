package org.seuffert.panopus;

public class OpusException extends RuntimeException {

    private final int errorCode;

    public OpusException(String message, int errorCode) {
        super(message + " (error " + errorCode + ")");
        this.errorCode = errorCode;
    }

    public int getErrorCode() {
        return errorCode;
    }
}
