package com.gadgetman.jarvis.testing;

import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

class FailOnUnimplementedTest {

    @Test
    void unimplementedBecomesAFailure() {
        assertInstanceOf(AssertionError.class,
                FailOnUnimplemented.translate(new UnimplementedOperationException("nope")));
    }

    @Test
    void otherExceptionsPassThrough() {
        RuntimeException e = new RuntimeException("real");
        assertSame(e, FailOnUnimplemented.translate(e));
    }
}
