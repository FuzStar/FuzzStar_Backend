package com.fuzstar.backend.media.storage;

import com.fuzstar.backend.config.BootstrapProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Duration;

/**
 * Generic S3 storage adapter (works with RustFS, MinIO, AWS S3, Aliyun OSS, Tencent COS).
 */
@Service
public class S3StorageService {
    private static final Logger log = LoggerFactory.getLogger(S3StorageService.class);

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final BootstrapProperties.S3Props props;
    private volatile boolean bucketVerified = false;

    public S3StorageService(S3Client s3Client, S3Presigner s3Presigner, BootstrapProperties bootstrapProperties) {
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
        this.props = bootstrapProperties.getS3();
    }

    public String getBucket() {
        return props.getBucket();
    }

    public void putObject(String key, byte[] data, String contentType) {
        ensureBucket();
        s3Client.putObject(PutObjectRequest.builder()
                        .bucket(props.getBucket())
                        .key(key)
                        .contentType(contentType)
                        .build(),
                RequestBody.fromBytes(data));
    }

    public void deleteObject(String key) {
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(props.getBucket())
                .key(key)
                .build());
    }

    public String presignGet(String key, int ttlSeconds) {
        GetObjectPresignRequest req = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofSeconds(Math.max(30, ttlSeconds)))
                .getObjectRequest(b -> b.bucket(props.getBucket()).key(key))
                .build();
        return s3Presigner.presignGetObject(req).url().toString();
    }

    public String presignPut(String key, String contentType, int ttlSeconds) {
        ensureBucket();
        PutObjectPresignRequest req = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofSeconds(Math.max(30, ttlSeconds)))
                .putObjectRequest(b -> b.bucket(props.getBucket()).key(key).contentType(contentType))
                .build();
        return s3Presigner.presignPutObject(req).url().toString();
    }

    private void ensureBucket() {
        if (bucketVerified || !props.isAutoCreateBucket()) {
            return;
        }
        synchronized (this) {
            if (bucketVerified) {
                return;
            }
            try {
                s3Client.headBucket(HeadBucketRequest.builder().bucket(props.getBucket()).build());
            } catch (NoSuchBucketException e) {
                s3Client.createBucket(CreateBucketRequest.builder().bucket(props.getBucket()).build());
                log.info("Created private S3 bucket: {}", props.getBucket());
            } catch (Exception e) {
                log.warn("Could not verify S3 bucket {}: {}", props.getBucket(), e.getMessage());
            }
            bucketVerified = true;
        }
    }
}
