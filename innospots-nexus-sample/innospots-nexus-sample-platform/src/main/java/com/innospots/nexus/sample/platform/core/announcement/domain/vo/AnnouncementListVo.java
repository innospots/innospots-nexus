package com.innospots.nexus.sample.platform.core.announcement.domain.vo;

import java.util.List;

/**
 * 公告列表视图。
 *
 * <p>MCP 规范要求 {@code structuredContent} 是 JSON object，裸数组会使其被丢弃；
 * 因此列表接口统一包成 {@code { items, total }}，模型既能逐条阅读也能直接拿到总数。</p>
 *
 * @param items 公告概要
 * @param total 记录数
 * @author Smars
 * @date 2026/12/02
 */
public record AnnouncementListVo(List<AnnouncementVo> items, int total) {

    /**
     * 由明细构建列表视图。
     *
     * @param items 公告概要
     * @return 列表视图
     */
    public static AnnouncementListVo of(List<AnnouncementVo> items) {
        List<AnnouncementVo> safe = items == null ? List.of() : List.copyOf(items);
        return new AnnouncementListVo(safe, safe.size());
    }
}
