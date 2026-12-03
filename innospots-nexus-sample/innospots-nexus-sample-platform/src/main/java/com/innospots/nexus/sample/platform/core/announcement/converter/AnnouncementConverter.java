package com.innospots.nexus.sample.platform.core.announcement.converter;

import com.innospots.nexus.sample.platform.core.announcement.domain.entity.AnnouncementEntity;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementVo;

/**
 * 公告实体到概要视图的转换。
 *
 * <p>三个服务（管理台、对外查询、发布返回）共用同一映射，避免字段遗漏导致状态或正文丢失。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
public final class AnnouncementConverter {

    private AnnouncementConverter() {
    }

    /**
     * 转换实体为概要视图。
     *
     * @param entity 持久化实体
     * @return 概要视图
     */
    public static AnnouncementVo toVo(AnnouncementEntity entity) {
        return new AnnouncementVo(
                entity.getAnnouncementId(),
                entity.getTitle(),
                entity.getBody(),
                entity.getStatus(),
                entity.getUpdatedAt());
    }
}
