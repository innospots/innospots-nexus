package com.innospots.nexus.sample.platform.console.announcement;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import lombok.RequiredArgsConstructor;

import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.core.endpoint.grant.EndpointModule;
import com.innospots.nexus.sample.platform.SamplePlatformConstant;
import com.innospots.nexus.sample.platform.console.announcement.endpoint.ConsoleAnnouncementEndpoint;
import com.innospots.nexus.sample.platform.console.announcement.service.ConsoleAnnouncementService;
import com.innospots.nexus.sample.platform.core.announcement.domain.enums.AnnouncementStatus;
import com.innospots.nexus.sample.platform.core.announcement.domain.request.AnnouncementCreateRequest;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementListVo;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementVo;

/**
 * 管理台公告 REST 实现。
 *
 * <p>绑定模块键 {@code sample}，使该实现类成为 grant 目录与 MCP 工具目录的候选来源。</p>
 *
 * @author Smars
 * @date 2026/12/01
 */
@EndpointModule(value = SamplePlatformConstant.MODULE_KEY, domain = SamplePlatformConstant.DOMAIN_KEY)
@Path(SamplePlatformConstant.CONSOLE_ANNOUNCEMENTS_PATH)
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "SampleAnnouncement", description = "示例公告")
@RequiredArgsConstructor
public class SampleConsoleAnnouncementEndpoint implements ConsoleAnnouncementEndpoint {

    private final ConsoleAnnouncementService consoleAnnouncementService;

    @Override
    public R<AnnouncementListVo> list(@QueryParam("status") AnnouncementStatus status) {
        return R.ok(AnnouncementListVo.of(consoleAnnouncementService.listByStatus(status)));
    }

    @Override
    public R<AnnouncementVo> publish(AnnouncementCreateRequest request) {
        return R.ok(consoleAnnouncementService.publish(request));
    }
}
