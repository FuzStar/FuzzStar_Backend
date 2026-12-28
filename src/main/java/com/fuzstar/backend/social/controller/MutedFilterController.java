package com.fuzstar.backend.social.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.model.UserMutedFilter;
import com.fuzstar.backend.social.service.MutedFilterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/users/me/muted-filters")
@Tag(name = "Muted Tags & Keywords")
public class MutedFilterController {

    private final MutedFilterService service;

    public MutedFilterController(MutedFilterService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<UserMutedFilter>> list(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.list(principal.userId()));
    }

    @PostMapping
    @Operation(summary = "Add a muted TAG or KEYWORD filter for personal feed filtering")
    public ApiResponse<UserMutedFilter> add(@Valid @RequestBody AddFilterRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.add(principal.userId(), req.filterType(), req.filterValue()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        service.delete(id, principal.userId());
        return ApiResponse.ok();
    }

    public record AddFilterRequest(
            @NotBlank @Pattern(regexp = "TAG|KEYWORD") String filterType,
            @NotBlank @Size(max = 80) String filterValue
    ) {}
}
