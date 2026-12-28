package com.fuzstar.backend.card;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@Tag(name = "Share Cards (Aggregated Payload for React Rendering)")
public class ShareCardController {

    private final ShareCardService shareCardService;

    public ShareCardController(ShareCardService shareCardService) {
        this.shareCardService = shareCardService;
    }

    @GetMapping("/api/v1/users/{username}/card")
    @Operation(summary = "Aggregated social introduction card (扩列名片) payload")
    public ApiResponse<Map<String, Object>> userCard(@PathVariable String username,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(shareCardService.userCard(username, viewerId, role));
    }

    @GetMapping("/api/v1/fursonas/{id}/card")
    @Operation(summary = "Aggregated fursona reference share card payload")
    public ApiResponse<Map<String, Object>> fursonaCard(@PathVariable Long id,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(shareCardService.fursonaCard(id, viewerId, role));
    }
}
