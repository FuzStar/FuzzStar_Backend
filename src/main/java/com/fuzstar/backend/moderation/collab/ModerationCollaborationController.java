package com.fuzstar.backend.moderation.collab;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/moderation")
@PreAuthorize("@rbac.hasPerm('moderation:review')")
@Tag(name = "Admin - Moderation Ticket Notes & Action Templates")
public class ModerationCollaborationController {

    private final ModerationCollaborationService service;

    public ModerationCollaborationController(ModerationCollaborationService service) {
        this.service = service;
    }

    @PostMapping("/tasks/{taskId}/notes")
    @Operation(summary = "Add an internal staff-only note to a moderation task")
    public ApiResponse<Map<String, Object>> addNote(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long taskId,
                                                    @Valid @RequestBody NoteRequest req) {
        return ApiResponse.ok(service.addInternalNote(principal.userId(), taskId, req.note()));
    }

    @GetMapping("/tasks/{taskId}/notes")
    @Operation(summary = "List internal staff notes on a moderation task")
    public ApiResponse<List<Map<String, Object>>> listNotes(@PathVariable Long taskId) {
        return ApiResponse.ok(service.listInternalNotes(taskId));
    }

    @GetMapping("/templates")
    @Operation(summary = "List standardized moderation response templates")
    public ApiResponse<List<Map<String, Object>>> listTemplates() {
        return ApiResponse.ok(service.listTemplates());
    }

    @PutMapping("/templates")
    @PreAuthorize("@rbac.hasPerm('moderation:review') and hasRole('ADMIN')")
    @Operation(summary = "Admin: create or update a moderation action template")
    public ApiResponse<Map<String, Object>> upsertTemplate(@Valid @RequestBody TemplateRequest req) {
        return ApiResponse.ok(service.upsertTemplate(req.templateCode(), req.title(),
                req.decision(), req.userMessage(), req.enabled()));
    }

    public record NoteRequest(@NotBlank @Size(max = 2000) String note) {}
    public record TemplateRequest(
            @NotBlank @Size(max = 64) String templateCode,
            @NotBlank @Size(max = 120) String title,
            @NotBlank @Size(max = 24) String decision,
            @NotBlank @Size(max = 2000) String userMessage,
            Boolean enabled
    ) {}
}
