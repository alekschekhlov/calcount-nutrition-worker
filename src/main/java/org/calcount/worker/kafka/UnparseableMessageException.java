package org.calcount.worker.kafka;

import org.calcount.worker.NonRetryableException;

/** The record is not a valid meals.requests.v1 message. Retrying cannot fix it: dead letter. */
public class UnparseableMessageException extends NonRetryableException {

    public UnparseableMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
