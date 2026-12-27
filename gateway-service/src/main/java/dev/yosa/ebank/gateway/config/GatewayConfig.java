package dev.yosa.ebank.gateway.config;

import org.springframework.cloud.client.discovery.ReactiveDiscoveryClient;
import org.springframework.cloud.gateway.discovery.DiscoveryClientRouteDefinitionLocator;
import org.springframework.cloud.gateway.discovery.DiscoveryLocatorProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;

@Configuration
public class GatewayConfig {

    @Bean
    RouteLocator creditRoutes(RouteLocatorBuilder routes,
            @Value("${CREDIT_SERVICE_URL:http://localhost:8084}") String credit,
            @Value("${NOTIFICATION_SERVICE_URL:http://localhost:8085}") String notifications) {
        return routes.routes()
                .route("credit-api", r -> r.path("/api/credit/**").uri(credit))
                .route("credit-notifications", r -> r.path("/api/notifications").uri(notifications))
                .build();
    }

    @Bean
    public DiscoveryClientRouteDefinitionLocator dynamicRoutes(
            ReactiveDiscoveryClient reactiveDiscoveryClient,
            DiscoveryLocatorProperties discoveryLocatorProperties) {
        return new DiscoveryClientRouteDefinitionLocator(reactiveDiscoveryClient, discoveryLocatorProperties);
    }
}
