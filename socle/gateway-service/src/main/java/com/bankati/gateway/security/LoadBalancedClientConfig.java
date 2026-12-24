package com.bankati.gateway.security;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/** Client HTTP qui résout les noms Eureka (http://user-service/...), comme les routes lb:// de la gateway. */
@Configuration
public class LoadBalancedClientConfig {

    @Bean
    @LoadBalanced
    public WebClient.Builder loadBalancedWebClientBuilder(ObservationRegistry observationRegistry) {
        // CFL-63 : la vérification du compte apparaît dans la trace de la requête
        return WebClient.builder().observationRegistry(observationRegistry);
    }
}
