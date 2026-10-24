package org.calcount.worker.claude;

/** Claude kept answering with something that does not fit the schema, even after the automatic re-asks. */
public class UnusableAnswerException extends RuntimeException {

    public UnusableAnswerException(String message, Throwable cause) {
        super(message, cause);
    }
}
