package org.seuffert.panopus;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OpusExceptionTest {

    @Test
    void messageIncludesErrorCode() {
        var ex = new OpusException("Something went wrong", -1);
        assertTrue(ex.getMessage().contains("-1"));
    }

    @Test
    void errorCodeIsPreserved() {
        var ex = new OpusException("encode failed", -4);
        assertEquals(-4, ex.getErrorCode());
    }

    @Test
    void isRuntimeException() {
        assertInstanceOf(RuntimeException.class, new OpusException("test", 0));
    }
}
