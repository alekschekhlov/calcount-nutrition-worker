package org.calcount.worker;

/** A failure that a retry cannot fix (a rejected request, a bad API key): straight to the DLQ. */
public abstract class NonRetryableException extends RuntimeException {

    protected NonRetryableException(String message, Throwable cause) {
        super(message, cause);
    }
}
