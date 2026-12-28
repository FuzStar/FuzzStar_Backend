package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.DataExportJobMapper;
import com.fuzstar.backend.identity.model.DataExportJob;
import com.fuzstar.backend.media.storage.S3StorageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class AsyncDataExportService {

    private final DataExportJobMapper jobMapper;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private S3StorageService storageService;

    public AsyncDataExportService(DataExportJobMapper jobMapper,
                                  DynamicConfigService configService,
                                  JsonMapper jsonMapper) {
        this.jobMapper = jobMapper;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public DataExportJob createZipExport(Long userId, Map<String, Object> payload) {
        int ttlHours = Math.max(1, configService.getInt("export.async.ttl_hours"));
        OffsetDateTime now = OffsetDateTime.now();
        DataExportJob job = new DataExportJob();
        job.setUserId(userId);
        job.setStatus("PENDING");
        job.setObjectKey("");
        job.setSizeBytes(0L);
        job.setErrorMessage("");
        job.setCreatedAt(now);
        jobMapper.insert(job);

        try {
            byte[] zipBytes = buildZip(payload);
            String key = "exports/" + userId + "/export-" + job.getId() + ".zip";
            if (storageService != null) {
                storageService.putObject(key, zipBytes, "application/zip");
            }
            job.setObjectKey(key);
            job.setSizeBytes((long) zipBytes.length);
            job.setStatus("READY");
            job.setCompletedAt(OffsetDateTime.now());
            job.setExpiresAt(OffsetDateTime.now().plusHours(ttlHours));
            jobMapper.updateById(job);
        } catch (Exception e) {
            job.setStatus("FAILED");
            job.setErrorMessage(e.getMessage() == null ? "export failed" : e.getMessage().substring(0, Math.min(480, e.getMessage().length())));
            jobMapper.updateById(job);
        }
        return job;
    }

    public Map<String, Object> getJobStatus(Long userId, Long jobId) {
        DataExportJob job = jobMapper.selectById(jobId);
        if (job == null || !userId.equals(job.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Export job not found");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("job", job);
        if ("READY".equals(job.getStatus()) && storageService != null && job.getObjectKey() != null && !job.getObjectKey().isBlank()) {
            out.put("downloadUrl", storageService.presignGet(job.getObjectKey(), 600));
        }
        return out;
    }

    public byte[] buildZip(Map<String, Object> payload) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            ZipEntry entry = new ZipEntry("personal-data.json");
            zos.putNextEntry(entry);
            zos.write(jsonMapper.writeValueAsBytes(payload));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }
}
