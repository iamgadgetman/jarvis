package com.gadgetman.jarvis.testing;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;

/**
 * MockBukkit aborts a test that reaches an API it does not implement, which
 * JUnit reports as skipped while the build stays green. This makes it a
 * failure that names the missing method.
 */
public final class FailOnUnimplemented
        implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler {

    @Override
    public void handleTestExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw translate(thrown);
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw translate(thrown);
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw translate(thrown);
    }

    static Throwable translate(Throwable thrown) {
        if (!(thrown instanceof UnimplementedOperationException)) return thrown;
        StackTraceElement[] trace = thrown.getStackTrace();
        String where = trace.length == 0 ? "an API" : trace[0].getClassName() + "#" + trace[0].getMethodName();
        return new AssertionError("MockBukkit does not implement " + where, thrown);
    }
}
