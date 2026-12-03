package com.innospots.nexus.sample.platform.console.announcement.endpoint;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.console.mcp.McpTool;
import com.innospots.nexus.console.mcp.McpToolHint;
import com.innospots.nexus.core.endpoint.grant.EndpointGrant;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;
import com.innospots.nexus.core.endpoint.grant.I18nLiteral;
import com.innospots.nexus.core.openapi.NexusAuthenticatedApi;
import com.innospots.nexus.sample.platform.SamplePlatformConstant;
import com.innospots.nexus.sample.platform.core.announcement.domain.enums.AnnouncementStatus;
import com.innospots.nexus.sample.platform.core.announcement.domain.request.AnnouncementCreateRequest;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementListVo;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementVo;

/**
 * 管理台公告 Jakarta REST 契约。
 *
 * <p>类级 {@code @Path} 与 {@code @EndpointModule} 由实现方声明；方法级 JAX-RS、
 * OpenAPI、{@code @EndpointGrant} 与 {@code @McpTool} 在此声明。</p>
 *
 * @author Smars
 * @date 2026/09/26
 */
@Path(SamplePlatformConstant.CONSOLE_ANNOUNCEMENTS_PATH)
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@NexusAuthenticatedApi
public interface ConsoleAnnouncementEndpoint {

    /**
     * 列出公告，可按状态筛选。
     *
     * @param status 状态筛选；为空时返回全部（含草稿）
     * @return 公告列表视图
     */
    @GET
    @EndpointGrant(
            action = EndpointGrantAction.READ,
            name = "sample.announcement.list",
            label = @I18nLiteral(pairs = {"zh-CN", "查询公告列表", "en", "List announcements"}))
    @Operation(operationId = "sampleAnnouncementList", summary = "查询公告列表")
    @Parameter(name = "status", description = "按状态筛选：DRAFT / PUBLISHED / ARCHIVED，缺省返回全部")
    @McpTool(
            name = "sample_announcement_list",
            title = "查询公告列表",
            description = "返回运营平台公告列表（含草稿与已发布），"
                    + "每条包含 announcementId、title、body、status、updatedAt。"
                    + "可选 status 参数按 DRAFT / PUBLISHED / ARCHIVED 过滤。",
            hint = McpToolHint.READ_ONLY)
    R<AnnouncementListVo> list(@QueryParam("status") AnnouncementStatus status);

    /**
     * 创建并发布公告。
     *
     * @param request 创建数据
     * @return 公告概要
     */
    @POST
    @Path("/publish")
    @EndpointGrant(
            action = EndpointGrantAction.CREATE,
            name = "sample.announcement.publish",
            label = @I18nLiteral(pairs = {"zh-CN", "发布公告", "en", "Publish announcement"}),
            auditLog = true)
    @Operation(operationId = "sampleAnnouncementPublish", summary = "创建并发布公告")
    @McpTool(
            name = "sample_announcement_publish",
            title = "发布公告",
            description = "创建一条公告并立即置为已发布状态。需要 title 与 body。",
            hint = McpToolHint.NEUTRAL)
    R<AnnouncementVo> publish(AnnouncementCreateRequest request);
}
