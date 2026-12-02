package com.innospots.nexus.sample.spring.platform;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Import;

import com.innospots.nexus.spring.ai.mcp.EnableNexusMcp;
import com.innospots.nexus.spring.platform.EnableNexusPlatform;
import com.innospots.nexus.sample.spring.platform.config.SampleAnnouncementConfiguration;
import com.innospots.nexus.sample.spring.platform.config.SampleAnnouncementMcpConfiguration;

/**
 * 示例：在 Nexus 运营平台之上启用示例领域扩展与 MCP Server。
 *
 * <p>组合 {@link EnableNexusPlatform}（console + platform 装配）、{@link EnableNexusMcp}
 * 与示例领域自身配置。</p>
 *
 * @author Smars
 * @date 2026/12/01
 * @see EnableNexusPlatform
 * @see EnableNexusMcp
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@EnableNexusPlatform
@EnableNexusMcp
@Import({
        SampleAnnouncementConfiguration.class,
        SampleAnnouncementMcpConfiguration.class
})
public @interface EnableNexusSamplePlatform {
}
