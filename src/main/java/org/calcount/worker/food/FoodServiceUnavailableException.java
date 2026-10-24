package org.calcount.worker.food;

/** food-service could not answer (down, timeout, 5xx, 409 in progress, 429): the Kafka listener retries. */
public class FoodServiceUnavailableException extends RuntimeException {

    public FoodServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
