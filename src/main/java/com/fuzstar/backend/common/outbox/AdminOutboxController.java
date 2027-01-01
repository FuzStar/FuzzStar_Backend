package com.fuzstar.backend.common.outbox;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.mq.MessageQueueRouter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/outbox")
@PreAuthorize("@rbac.hasPerm('outbox:manage')")
@Tag(name = "Admin - Transactional Outbox & Pluggable MQ")
public class AdminOutboxController {

    private final OutboxService outboxService;
    private final MessageQueueRouter mqRouter;

    public AdminOutboxController(OutboxService outboxService, MessageQueueRouter mqRouter) {
        this.outboxService = outboxService;
        this.mqRouter = mqRouter;
    }

    @GetMapping("/dead")
    @Operation(summary = "List dead-letter outbox events")
    public ApiResponse<List<DomainEventOutbox>> deadLetters(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(outboxService.listDeadLetters(limit));
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Replay a dead-letter outbox event")
    public ApiResponse<DomainEventOutbox> retry(@PathVariable Long id) {
        return ApiResponse.ok(outboxService.retryDeadLetter(id));
    }

    @GetMapping("/mq-providers")
    @Operation(summary = "List active MQ provider and reserved MQ adapters status")
    public ApiResponse<Map<String, Object>> mqProviders() {
        return ApiResponse.ok(mqRouter.listProviders());
    }
}
