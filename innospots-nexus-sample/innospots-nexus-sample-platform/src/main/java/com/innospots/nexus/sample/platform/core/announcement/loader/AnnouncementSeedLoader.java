package com.innospots.nexus.sample.platform.core.announcement.loader;

import java.util.List;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import com.innospots.nexus.sample.platform.core.announcement.dao.AnnouncementDao;
import com.innospots.nexus.sample.platform.core.announcement.domain.entity.AnnouncementEntity;
import com.innospots.nexus.sample.platform.core.announcement.domain.request.AnnouncementCreateRequest;
import com.innospots.nexus.sample.platform.core.announcement.service.AnnouncementService;

/**
 * 启动期种子公告加载器示例。
 *
 * <p>样例库默认是空表，管理台列表与 {@code sample_announcement_list} 工具都会返回空数组，
 * 无法演示查询链路。这里在表为空时写入一组覆盖草稿与已发布状态的示例公告，
 * 已有数据时直接跳过，避免覆盖运营人员在管理台的手工调整。</p>
 *
 * @author Smars
 * @date 2026/09/26
 */
@Slf4j
@RequiredArgsConstructor
public class AnnouncementSeedLoader {

    /**
     * 已发布示例：对模型和对外接口都可见。
     */
    private static final List<AnnouncementCreateRequest> PUBLISHED_SEEDS = List.of(
            new AnnouncementCreateRequest(
                    "平台 0.1 上线公告",
                    "Innospots Nexus 运营管理平台已完成首次发布，包含租户、用户、角色、"
                            + "数据字典与审计日志等基础能力。"),
            new AnnouncementCreateRequest(
                    "系统维护窗口通知",
                    "每周日 02:00-04:00 为例行维护窗口，期间管理台可能短暂不可用，请提前安排操作。"),
            new AnnouncementCreateRequest(
                    "审计日志保留策略",
                    "审计日志默认保留 180 天，超期记录将自动归档；如需延长保留期请联系平台管理员。"));

    /**
     * 草稿示例：仅管理台可见，用于演示 DRAFT 状态。
     */
    private static final List<AnnouncementCreateRequest> DRAFT_SEEDS = List.of(
            new AnnouncementCreateRequest(
                    "权限模型升级预告",
                    "下一版本将引入更细粒度的操作授权分组，草稿待评审后再发布。"),
            new AnnouncementCreateRequest(
                    "新增数据字典批量导入",
                    "计划支持 Excel 批量导入字典类型与字典项，草稿待确认交互细节。"));

    private final AnnouncementService announcementService;

    private final AnnouncementDao announcementDao;

    /**
     * 在应用启动时写入示例公告。
     *
     * <p>幂等语义：表内已有任意记录时整体跳过，因此重启不会重复插入。</p>
     */
    public void loadDefaults() {
        Long existing = announcementDao.selectCount(Wrappers.<AnnouncementEntity>lambdaQuery());
        if (existing != null && existing > 0) {
            log.info("sample announcement seed skipped, existing records: {}", existing);
            return;
        }
        for (AnnouncementCreateRequest seed : PUBLISHED_SEEDS) {
            announcementService.create(seed, true);
        }
        for (AnnouncementCreateRequest seed : DRAFT_SEEDS) {
            announcementService.create(seed, false);
        }
        log.info(
                "sample announcement seed loaded, published={}, draft={}",
                PUBLISHED_SEEDS.size(),
                DRAFT_SEEDS.size());
    }
}
