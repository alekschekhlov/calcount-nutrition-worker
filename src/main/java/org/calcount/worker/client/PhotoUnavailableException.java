package org.calcount.worker.client;

/** The photo could not be downloaded from the client right now: the listener retries. */
public class PhotoUnavailableException extends RuntimeException {

    public PhotoUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
