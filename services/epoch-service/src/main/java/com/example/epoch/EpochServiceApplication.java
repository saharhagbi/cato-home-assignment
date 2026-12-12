package com.example.epoch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** Entry point of the epoch service: converts ISO-8601 date-times to Unix epoch seconds. */
@SpringBootApplication
public class EpochServiceApplication {

    private static final Logger log = LoggerFactory.getLogger(EpochServiceApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(EpochServiceApplication.class, args);
    }

    /** States the effective configuration once at startup (Spring already logs the port). */
    @Bean
    ApplicationRunner logEffectiveConfig(
            @Value("${epoch.endpoint-path}") String endpointPath,
            @Value("${epoch.max-request-bytes}") long maxRequestBytes) {
        return args ->
                log.info(
                        "serving POST {}, max request body {} bytes",
                        endpointPath,
                        maxRequestBytes);
    }
}
