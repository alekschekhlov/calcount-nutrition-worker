package org.calcount.worker.kafka;

import org.calcount.messages.ErrorBlock;
import org.calcount.messages.ErrorCode;
import org.calcount.worker.NonRetryableException;
import org.calcount.worker.claude.ClaudeUnavailableException;
import org.calcount.worker.food.FoodServiceUnavailableException;

/**
 * One mapping from an exception to the error of the failed result. The same code goes into the DLQ
 * headers, so the result and the dead letter always agree.
 */
public final class ErrorCodes {

    private ErrorCodes() {}

    /**
     * @param failure whatever the listener threw, possibly wrapped (Spring Kafka wraps in
     *        ListenerExecutionFailedException)
     * @return LLM_UNAVAILABLE or FOOD_SERVICE_UNAVAILABLE (retryable) when such an exception is anywhere in
     *         the cause chain; otherwise INTERNAL (not retryable) naming the root cause class. Details never
     *         include user data or the stack, since they reach the user's result
     */
    public static ErrorBlock from(Throwable failure) {
        Throwable cause = failure;
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof ClaudeUnavailableException || t instanceof FoodServiceUnavailableException) {
                cause = t;
                break;
            }
        }
        if (cause instanceof ClaudeUnavailableException) {
            return new ErrorBlock(ErrorCode.LLM_UNAVAILABLE, true, "Claude API unavailable: " + cause.getMessage());
        }
        if (cause instanceof FoodServiceUnavailableException) {
            return new ErrorBlock(ErrorCode.FOOD_SERVICE_UNAVAILABLE, true, "food-service unavailable");
        }
        // Spring Kafka wraps the real failure; report the one the listener actually threw.
        Throwable root = rootOf(failure);
        // Our own non-retryable exceptions carry safe English messages (a status, a missing setting).
        String detail = root instanceof NonRetryableException
                ? root.getClass().getSimpleName() + ": " + root.getMessage()
                : "unexpected " + root.getClass().getSimpleName();
        return new ErrorBlock(ErrorCode.INTERNAL, false, detail);
    }

    /** Unwraps only the Spring Kafka wrapper, not the whole chain. */
    private static Throwable rootOf(Throwable failure) {
        Throwable root = failure;
        while (root instanceof org.springframework.kafka.listener.ListenerExecutionFailedException
                && root.getCause() != null) {
            root = root.getCause();
        }
        return root;
    }
}
