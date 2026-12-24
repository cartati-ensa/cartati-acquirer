package com.bankati.gateway.config;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;

/** CFL-63 : traces Zipkin. Les sondes de santé de Docker n'y vont pas, elles noieraient les vraies requêtes. */
@Configuration
public class TracingConfig {

    @Bean
    public ObservationPredicate ignoreActuator() {
        return (name, context) -> !(context instanceof ServerRequestObservationContext server
                && server.getCarrier().getURI().getPath().startsWith("/actuator"));
    }
}
