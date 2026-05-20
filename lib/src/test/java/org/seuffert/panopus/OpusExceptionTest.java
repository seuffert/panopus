package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OpusExceptionTest {

    @Test
    void messageIncludesErrorCode() {
        var ex = new OpusException("Something went wrong", -1);
        var msg = ex.getMessage();
        assertNotNull(msg);
        assertTrue(msg.contains("-1"));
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
