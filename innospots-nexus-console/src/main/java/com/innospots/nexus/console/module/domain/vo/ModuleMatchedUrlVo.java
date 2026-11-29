package com.innospots.nexus.console.module.domain.vo;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * 模块 URL 匹配声明。
 *
 * @param domainKey    领域键
 * @param moduleKey    模块键
 * @param entryPageKey 模块入口页键；用于页面授权校验
 * @param matchedUrls  该模块声明匹配的请求 URL
 */
@Schema(name = "ModuleMatchedUrlVo", description = "模块 URL 匹配声明")
public record ModuleMatchedUrlVo(
        @Schema(description = "领域键", required = true)
        String domainKey,
        @Schema(description = "模块键", required = true)
        String moduleKey,
        @Schema(description = "模块入口页键")
        String entryPageKey,
        @Schema(description = "匹配的请求 URL")
        List<String> matchedUrls
) {

    public ModuleMatchedUrlVo {
        matchedUrls = matchedUrls == null ? List.of() : List.copyOf(matchedUrls);
    }
}
