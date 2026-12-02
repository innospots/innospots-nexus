package com.innospots.nexus.sample.spring.platform.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.mybatis.spring.annotation.MapperScan;

import com.innospots.nexus.sample.platform.console.announcement.SampleConsoleAnnouncementEndpoint;
import com.innospots.nexus.sample.platform.console.announcement.service.ConsoleAnnouncementService;
import com.innospots.nexus.sample.platform.core.announcement.dao.AnnouncementDao;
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
