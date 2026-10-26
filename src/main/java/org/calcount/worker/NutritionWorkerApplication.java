package org.calcount.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of nutrition-worker: consumes meals.requests.v1, asks Claude and food-service, publishes
 * meals.results.v1. {@code @ConfigurationPropertiesScan} registers the {@code worker.*} property records.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class NutritionWorkerApplication {

    public static void main(String[] args) {
        SpringApplication.run(NutritionWorkerApplication.class, args);
    }
}
