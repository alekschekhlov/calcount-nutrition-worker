package org.calcount.worker.claude;

/** The Claude API could not answer (429, 529, 5xx, timeout) after the SDK's own retries: the listener retries. */
public class ClaudeUnavailableException extends RuntimeException {

    public ClaudeUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
