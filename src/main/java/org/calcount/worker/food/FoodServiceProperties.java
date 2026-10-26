package org.calcount.worker.food;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Properties under {@code worker.food-service}.
 *
 * @param baseUrl food-service root URL without trailing slash (env FOOD_SERVICE_URL); default
 *        http://localhost:8080
 */
@ConfigurationProperties("worker.food-service")
public record FoodServiceProperties(@DefaultValue("http://localhost:8080") String baseUrl) {}
