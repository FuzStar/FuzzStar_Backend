package com.fuzstar.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

@Configuration
public class S3StorageConfig {

    @Bean
    public S3Client s3Client(BootstrapProperties props) {
        BootstrapProperties.S3Props s3 = props.getS3();
        AwsBasicCredentials creds = AwsBasicCredentials.create(s3.getAccessKey(), s3.getSecretKey());
        return S3Client.builder()
                .endpointOverride(URI.create(s3.getEndpoint()))
                .credentialsProvider(StaticCredentialsProvider.create(creds))
                .region(Region.of(s3.getRegion()))
                .forcePathStyle(s3.isForcePathStyle())
                .build();
    }

    @Bean
    public S3Presigner s3Presigner(BootstrapProperties props) {
        BootstrapProperties.S3Props s3 = props.getS3();
        AwsBasicCredentials creds = AwsBasicCredentials.create(s3.getAccessKey(), s3.getSecretKey());
        String endpoint = (s3.getPublicEndpoint() != null && !s3.getPublicEndpoint().isBlank())
                ? s3.getPublicEndpoint()
                : s3.getEndpoint();
        return S3Presigner.builder()
                .endpointOverride(URI.create(endpoint))
                .credentialsProvider(StaticCredentialsProvider.create(creds))
                .region(Region.of(s3.getRegion()))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(s3.isForcePathStyle())
                        .build())
                .build();
    }
}
