package com.innospots.nexus.sample.platform.core.announcement.loader;

import lombok.RequiredArgsConstructor;

import com.innospots.nexus.core.bootstrap.NexusStartupContext;
import com.innospots.nexus.core.bootstrap.NexusStartupTask;

/**
 * 把 {@link AnnouncementSeedLoader} 接入启动编排。
 *
 * <p>种子必须在 console bootstrap 之后执行：那时数据源与 schema 已就绪，
 * 且不会与角色/用户同步争用同一批初始化步骤。</p>
 *
 * @author Smars
 * @date 2026/12/02
 * @see NexusStartupTask
 */
@RequiredArgsConstructor
public class AnnouncementSeedStartupTask implements NexusStartupTask {

    /**
     * 排在 console bootstrap 之后执行（bootstrap 任务 order 为个位数）。
     */
    private static final int ORDER = 900;

    private final AnnouncementSeedLoader announcementSeedLoader;

    @Override
    public String name() {
        return "sample-announcement-seed";
    }

    @Override
    public int order() {
        return ORDER;
    }

    @Override
    public void run(NexusStartupContext context) {
        announcementSeedLoader.loadDefaults();
    }
}
