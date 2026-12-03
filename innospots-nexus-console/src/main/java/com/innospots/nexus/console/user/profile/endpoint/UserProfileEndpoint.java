package com.innospots.nexus.console.user.profile.endpoint;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;
import com.innospots.nexus.core.endpoint.grant.EndpointGrant;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;
import com.innospots.nexus.core.endpoint.grant.I18nLiteral;
import com.innospots.nexus.core.openapi.NexusAuthenticatedApi;

/**
 * 当前登录用户档案 REST 契约。
 *
 * <p>类级 {@code @Path} 与 {@code @EndpointModule} 由业务域实现绑定：
 * portal 绑定租户域路径，platform 绑定运营平台路径。</p>
 *
 * <p>只返回<b>当前会话主体自己的</b>档案：用户标识必须由实现方从
 * 请求上下文（{@code TLC}）解析，<b>不得</b>接受请求参数指定其他用户。
 * 按 ID 查询任意用户属于管理能力，由各自的用户管理接口提供。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "UserProfile", description = "当前用户档案")
@NexusAuthenticatedApi
public interface UserProfileEndpoint {

    /**
     * 查询当前登录用户自己的档案。
     *
     * <p>只要求已认证，不要求额外功能权限：新用户登录后必须能读到自己的基本信息。</p>
     *
     * @return 当前用户档案
     */
    @GET
    @EndpointGrant(
            action = EndpointGrantAction.READ,
            name = "user.profile.get",
            label = @I18nLiteral(pairs = {"zh-CN", "查询当前用户档案", "en", "Get current user profile"}),
            ignorePermission = true)
    @Operation(operationId = "userProfileGet", summary = "查询当前用户档案")
    R<UserProfileVo> getCurrentProfile();
}
