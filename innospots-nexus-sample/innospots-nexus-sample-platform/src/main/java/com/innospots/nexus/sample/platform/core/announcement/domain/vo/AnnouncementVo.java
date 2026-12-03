package com.innospots.nexus.sample.platform.core.announcement.domain.vo;

import java.time.LocalDateTime;

import com.innospots.nexus.sample.platform.core.announcement.domain.enums.AnnouncementStatus;

/**
 * 公告概要。
 *
 * <p>包含 {@code body} 与 {@code updatedAt}：MCP 工具把它交给模型直接阅读，
 * 只有标题时模型无法总结内容，也无法判断新旧。</p>
 *
 * @param announcementId 标识
 * @param title          标题
 * @param body           正文
 * @param status         状态
 * @param updatedAt      最后更新时间
 * @author Smars
 * @date 2026/09/26
 */
public record AnnouncementVo(
        String announcementId,
        String title,
        String body,
        AnnouncementStatus status,
        LocalDateTime updatedAt) {
}
