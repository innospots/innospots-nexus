package com.innospots.nexus.sample.platform.console.announcement.service;

import java.util.List;

import lombok.RequiredArgsConstructor;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import com.innospots.nexus.sample.platform.core.announcement.converter.AnnouncementConverter;
import com.innospots.nexus.sample.platform.core.announcement.dao.AnnouncementDao;
import com.innospots.nexus.sample.platform.core.announcement.domain.entity.AnnouncementEntity;
import com.innospots.nexus.sample.platform.core.announcement.domain.enums.AnnouncementStatus;
import com.innospots.nexus.sample.platform.core.announcement.domain.request.AnnouncementCreateRequest;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementVo;
import com.innospots.nexus.sample.platform.core.announcement.service.AnnouncementService;

/**
 * 管理台侧公告编排（发布、草稿管理等）。
 *
 * @author Smars
 * @date 2026/09/26
 */
@RequiredArgsConstructor
public class ConsoleAnnouncementService {

    private final AnnouncementService announcementService;
    private final AnnouncementDao announcementDao;

    /**
     * 列出全部公告（含草稿），按状态与标题排序，已发布在前。
     *
     * @return 公告概要列表
     */
    public List<AnnouncementVo> listAll() {
        return announcementDao.selectList(
                        Wrappers.<AnnouncementEntity>lambdaQuery()
                                .orderByAsc(AnnouncementEntity::getStatus)
                                .orderByAsc(AnnouncementEntity::getTitle))
                .stream()
                .map(AnnouncementConverter::toVo)
                .toList();
    }

    /**
     * 按状态筛选公告。
     *
     * @param status 状态；为空时返回全部
     * @return 公告概要列表
     */
    public List<AnnouncementVo> listByStatus(AnnouncementStatus status) {
        if (status == null) {
            return listAll();
        }
        return announcementDao.selectList(
                        Wrappers.<AnnouncementEntity>lambdaQuery()
                                .eq(AnnouncementEntity::getStatus, status)
                                .orderByAsc(AnnouncementEntity::getTitle))
                .stream()
                .map(AnnouncementConverter::toVo)
                .toList();
    }

    /**
     * 管理台创建并立即发布公告。
     *
     * @param request 创建数据
     * @return 公告概要
     */
    public AnnouncementVo publish(AnnouncementCreateRequest request) {
        return announcementService.create(request, true);
    }
}
