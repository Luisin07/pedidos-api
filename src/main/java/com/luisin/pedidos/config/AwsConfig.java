package com.luisin.pedidos.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.SnsClientBuilder;

import java.net.URI;
import java.time.Duration;

@Configuration
public class AwsConfig {

    // ===== BLOCO 1: cliente_sns (endpoint vazio usa a AWS real) =====
    @Bean
    public SnsClient snsClient(
            @Value("${aws.endpoint}") String endpoint,
            @Value("${aws.regiao}") String regiao) {
        SnsClientBuilder cliente = SnsClient.builder()
                .region(Region.of(regiao))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(3)));

        if (!endpoint.isBlank()) {
            cliente.endpointOverride(URI.create(endpoint));
            cliente.credentialsProvider(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create("test", "test")));
        }
        return cliente.build();
    }
}