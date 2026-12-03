package com.innospots.nexus.sample.spring.platform.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.mybatis.spring.annotation.MapperScan;

import com.innospots.nexus.core.bootstrap.NexusStartupTask;
import com.innospots.nexus.sample.platform.console.announcement.SampleConsoleAnnouncementEndpoint;
import com.innospots.nexus.sample.platform.console.announcement.service.ConsoleAnnouncementService;
import com.innospots.nexus.sample.platform.core.announcement.dao.AnnouncementDao;
import com.innospots.nexus.sample.platform.core.announcement.loader.AnnouncementSeedLoader;
import com.innospots.nexus.sample.platform.core.announcement.loader.AnnouncementSeedStartupTask;
import com.innospots.nexus.sample.platform.core.announcement.operator.AnnouncementOperator;
import com.innospots.nexus.sample.platform.core.announcement.service.AnnouncementService;

/**
 * 示例公告领域的 Spring 装配。
 *
 * <p>演示领域库如何以纯 Java 方式声明依赖，再由宿主配置类装配为 Bean。</p>
 *
 * @author Smars
 * @date 2026/12/01
 */
@Configuration
@MapperScan(basePackages = "com.innospots.nexus.sample.platform.core.announcement.dao")
public class SampleAnnouncementConfiguration {

    @Bean
    AnnouncementOperator announcementOperator(AnnouncementDao announcementDao) {
        return new AnnouncementOperator(announcementDao);
    }

    @Bean
    AnnouncementService announcementService(AnnouncementOperator announcementOperator) {
        return new AnnouncementService(announcementOperator);
    }

    @Bean
    ConsoleAnnouncementService consoleAnnouncementService(
            AnnouncementService announcementService,
            AnnouncementDao announcementDao) {
        return new ConsoleAnnouncementService(announcementService, announcementDao);
    }

    @Bean
    AnnouncementSeedLoader announcementSeedLoader(
            AnnouncementService announcementService,
            AnnouncementDao announcementDao) {
        return new AnnouncementSeedLoader(announcementService, announcementDao);
    }

    /**
     * 种子公告的启动任务。
     *
     * <p>没有这个 Bean 时 {@link AnnouncementSeedLoader} 只是死代码：表保持为空，
     * 管理台列表与 {@code sample_announcement_list} 都会返回空数组。</p>
     *
     * @param announcementSeedLoader 种子加载器
     * @return 启动任务
     */
    @Bean
    NexusStartupTask announcementSeedStartupTask(AnnouncementSeedLoader announcementSeedLoader) {
        return new AnnouncementSeedStartupTask(announcementSeedLoader);
    }

    /**
     * 管理台公告端点；带 {@code @EndpointModule}，会进入 grant 目录与 MCP 工具目录。
     *
     * @param consoleAnnouncementService 公告编排
     * @return 端点实例
     */
    @Bean
    @Lazy
    SampleConsoleAnnouncementEndpoint sampleConsoleAnnouncementEndpoint(
            ConsoleAnnouncementService consoleAnnouncementService) {
        return new SampleConsoleAnnouncementEndpoint(consoleAnnouncementService);
    }
}
