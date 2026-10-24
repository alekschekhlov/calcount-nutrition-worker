package org.calcount.worker.claude;

import org.calcount.worker.NonRetryableException;

/** The Claude API refused the request (bad key, bad request): a retry gets the same answer. */
public class ClaudeRejectedException extends NonRetryableException {

    public ClaudeRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
