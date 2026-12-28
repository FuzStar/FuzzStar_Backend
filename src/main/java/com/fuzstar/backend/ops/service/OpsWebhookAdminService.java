package com.fuzstar.backend.ops.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.ops.mapper.OpsWebhookMapper;
import com.fuzstar.backend.ops.model.OpsWebhook;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class OpsWebhookAdminService {

    private final OpsWebhookMapper mapper;

    public OpsWebhookAdminService(OpsWebhookMapper mapper) {
        this.mapper = mapper;
    }

    public List<OpsWebhook> list() {
        List<OpsWebhook> rows = mapper.selectList(new LambdaQueryWrapper<OpsWebhook>()
                .orderByDesc(OpsWebhook::getCreatedAt));
        rows.forEach(r -> r.setSecretKey(r.getSecretKey() == null || r.getSecretKey().isBlank() ? "" : "***"));
        return rows;
    }

    public OpsWebhook create(String name, String targetUrl, String secretKey,
                             List<String> eventTypes, Boolean enabled, Long creatorId) {
        OpsWebhookService.validateSafeUrl(targetUrl);
        OffsetDateTime now = OffsetDateTime.now();
        OpsWebhook w = new OpsWebhook();
        w.setName(name.trim());
        w.setTargetUrl(targetUrl.trim());
        w.setSecretKey(secretKey == null ? "" : secretKey.trim());
        w.setEventTypes(eventTypes == null ? List.of("*") : eventTypes);
        w.setEnabled(enabled == null || enabled);
        w.setCreatedBy(creatorId);
        w.setCreatedAt(now);
        w.setUpdatedAt(now);
        mapper.insert(w);
        w.setSecretKey(w.getSecretKey().isBlank() ? "" : "***");
        return w;
    }

    public void delete(Long id) {
        if (mapper.deleteById(id) == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Webhook not found");
        }
    }
}
