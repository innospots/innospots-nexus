package com.innospots.nexus.portal.user.endpoint;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import lombok.RequiredArgsConstructor;

import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.base.exception.NexusException;
import com.innospots.nexus.console.user.profile.api.CurrentUserProfileProvider;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;
import com.innospots.nexus.console.user.profile.endpoint.UserProfileEndpoint;
import com.innospots.nexus.console.user.profile.status.UserProfileStatusCode;

/**
 * 租户域当前用户档案 REST 资源。
 *
 * <p>契约由 console 的 {@link UserProfileEndpoint} 定义；本类只绑定租户域路径与实现。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
@Path("/tenant/user/profile")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "TenantUserProfile", description = "租户域当前用户档案")
@RequiredArgsConstructor
public class TenantUserProfileEndpoint implements UserProfileEndpoint {

    private final CurrentUserProfileProvider currentUserProfileProvider;

    @Override
    public R<UserProfileVo> getCurrentProfile() {
        UserProfileVo profile = currentUserProfileProvider.currentProfile()
                .orElseThrow(() -> NexusException.build(UserProfileStatusCode.PROFILE_NOT_FOUND));
        return R.ok(profile);
    }
}
