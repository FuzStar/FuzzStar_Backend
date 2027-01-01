package com.fuzstar.backend.growth.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.growth.model.GrowthLevelConfig;
import com.fuzstar.backend.growth.model.UserGrowthAccount;
import com.fuzstar.backend.growth.model.UserPointLedger;
import com.fuzstar.backend.growth.service.GrowthAndPointsService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/growth")
@Tag(name = "User Growth, Levels & Points")
public class GrowthController {

    private final GrowthAndPointsService service;

    public GrowthController(GrowthAndPointsService service) {
        this.service = service;
    }

    @GetMapping("/me")
    public ApiResponse<UserGrowthAccount> me(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.getOrCreateAccount(principal.userId()));
    }

    @PostMapping("/checkin")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Perform daily check-in to earn configurable XP, points, and streak bonus")
    public ApiResponse<Map<String, Object>> checkin(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.dailyCheckin(principal.userId()));
    }

    @GetMapping("/me/ledger")
    public ApiResponse<List<UserPointLedger>> ledger(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @RequestParam(defaultValue = "30") int limit) {
        return ApiResponse.ok(service.listLedger(principal.userId(), limit));
    }

    @GetMapping("/levels")
    public ApiResponse<List<GrowthLevelConfig>> levels() {
        return ApiResponse.ok(service.listLevels());
    }

    @GetMapping("/leaderboard")
    public ApiResponse<List<UserGrowthAccount>> leaderboard(@RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(service.leaderboard(limit));
    }

    @PutMapping("/admin/levels/{levelNo}")
    @PreAuthorize("@rbac.hasPerm('growth:manage')")
    @Operation(summary = "Dynamically configure a growth level threshold, title, badge, and perks")
    public ApiResponse<GrowthLevelConfig> upsertLevel(@PathVariable int levelNo,
                                                      @Valid @RequestBody LevelConfigRequest req) {
        return ApiResponse.ok(service.upsertLevel(levelNo, req.title(), req.minXp(), req.badgeCode(), req.perksJson()));
    }

    @DeleteMapping("/admin/levels/{levelNo}")
    @PreAuthorize("@rbac.hasPerm('growth:manage')")
    @Operation(summary = "Delete a custom growth level configuration (level 1 cannot be deleted)")
    public ApiResponse<Void> deleteLevel(@PathVariable int levelNo) {
        service.deleteLevel(levelNo);
        return ApiResponse.ok();
    }

    public record LevelConfigRequest(@NotBlank @Size(max = 64) String title,
                                     @Min(0) long minXp,
                                     @Size(max = 48) String badgeCode,
                                     @Size(max = 2000) String perksJson) {}
}
