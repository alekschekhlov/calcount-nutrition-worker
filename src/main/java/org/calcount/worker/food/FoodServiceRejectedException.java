package org.calcount.worker.food;

import org.calcount.worker.NonRetryableException;

/** food-service refused the request (400, 404, 422...): a retry would get the same answer. */
public class FoodServiceRejectedException extends NonRetryableException {

    public FoodServiceRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
