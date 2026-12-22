package com.fuzstar.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "fuzzstar.bootstrap")
public class BootstrapProperties {
    private String jwkMasterKey;
    private String jwkMasterPreviousKey = "";
    private String issuerUri;
    private String mailFrom;
    private S3Props s3 = new S3Props();

    public String getJwkMasterKey() { return jwkMasterKey; }
    public void setJwkMasterKey(String jwkMasterKey) { this.jwkMasterKey = jwkMasterKey; }
    public String getJwkMasterPreviousKey() { return jwkMasterPreviousKey; }
    public void setJwkMasterPreviousKey(String jwkMasterPreviousKey) {
        this.jwkMasterPreviousKey = jwkMasterPreviousKey == null ? "" : jwkMasterPreviousKey.trim();
    }
    public String getIssuerUri() { return issuerUri; }
    public void setIssuerUri(String issuerUri) { this.issuerUri = issuerUri; }
    public String getMailFrom() { return mailFrom; }
    public void setMailFrom(String mailFrom) { this.mailFrom = mailFrom; }
    public S3Props getS3() { return s3; }
    public void setS3(S3Props s3) { this.s3 = s3; }

    public static class S3Props {
        private String endpoint;
        private String publicEndpoint;
        private String region;
        private String accessKey;
        private String secretKey;
        private String bucket;
        private boolean forcePathStyle = true;
        private boolean autoCreateBucket = true;

        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
        public String getPublicEndpoint() { return publicEndpoint; }
        public void setPublicEndpoint(String publicEndpoint) { this.publicEndpoint = publicEndpoint; }
        public String getRegion() { return region; }
        public void setRegion(String region) { this.region = region; }
        public String getAccessKey() { return accessKey; }
        public void setAccessKey(String accessKey) { this.accessKey = accessKey; }
        public String getSecretKey() { return secretKey; }
        public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
        public String getBucket() { return bucket; }
        public void setBucket(String bucket) { this.bucket = bucket; }
        public boolean isForcePathStyle() { return forcePathStyle; }
        public void setForcePathStyle(boolean forcePathStyle) { this.forcePathStyle = forcePathStyle; }
        public boolean isAutoCreateBucket() { return autoCreateBucket; }
        public void setAutoCreateBucket(boolean autoCreateBucket) { this.autoCreateBucket = autoCreateBucket; }
    }
}
