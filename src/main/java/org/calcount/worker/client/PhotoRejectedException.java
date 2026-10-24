package org.calcount.worker.client;

import org.calcount.worker.NonRetryableException;

/** The photo cannot be used (unknown provider or file, too large): a retry would not help. */
public class PhotoRejectedException extends NonRetryableException {

    public PhotoRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
