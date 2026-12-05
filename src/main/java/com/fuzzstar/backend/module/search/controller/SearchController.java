package com.fuzzstar.backend.module.search.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.search.service.SearchService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全文搜索接口。type 可选 topic/reply/post，缺省查全部三类。
 */
@RestController
@RequestMapping("/api")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/search")
    public ApiResult<SearchService.SearchResp> search(@AuthenticationPrincipal Jwt jwt,
                                                      @RequestParam String q,
                                                      @RequestParam(required = false) String type,
                                                      @RequestParam(required = false) Long sectionId,
                                                      @RequestParam(defaultValue = "10") int limit) {
        return ApiResult.ok(searchService.search(q, type, sectionId, limit));
    }
}
