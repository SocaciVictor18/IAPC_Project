package com.iapc.retrieval.post;

import com.iapc.retrieval.post.config.PostProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

@SpringBootApplication
@EnableConfigurationProperties(PostProperties.class)
public class RetrievalPostApplication {

    public static void main(String[] args) {
        SpringApplication.run(RetrievalPostApplication.class, args);
    }

    /** The normal builder (the Eureka client uses this one to reach the Eureka server by its real address). */
    @Bean
    @Primary
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    /** Only for calls to other services by name (http://retrieval-pre), resolved through Eureka. */
    @Bean
    @LoadBalanced
    RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }
}
