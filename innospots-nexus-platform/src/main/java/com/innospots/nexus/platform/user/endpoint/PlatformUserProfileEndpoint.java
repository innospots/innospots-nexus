package com.innospots.nexus.platform.user.endpoint;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import lombok.RequiredArgsConstructor;

import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.base.exception.NexusException;
import com.innospots.nexus.base.thread.TLC;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;
import com.innospots.nexus.console.user.profile.endpoint.UserProfileEndpoint;
import com.innospots.nexus.console.user.profile.status.UserProfileStatusCode;
import com.innospots.nexus.core.endpoint.grant.EndpointModule;
import com.innospots.nexus.platform.config.PlatformConstant;
import com.innospots.nexus.platform.entry.BuiltinPlatformEntryPlugins;
import com.innospots.nexus.platform.user.adapter.PlatformCurrentUserProfileProvider;

/**
 * 运营管理平台当前用户档案 REST 资源。
 *
 * <p>契约由 console 的 {@link UserProfileEndpoint} 定义；本类只绑定运营平台路径与实现。</p>
 *
 * <p>校验当前令牌声明的安全域与档案实体的安全域一致，避免用运营平台令牌
 * 读到租户域后台账号的档案。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
@EndpointModule(value = "user", domain = BuiltinPlatformEntryPlugins.OPERATION_DOMAIN_KEY)
@Path(PlatformConstant.USER_PROFILE_PATH)
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "PlatformUserProfile", description = "运营平台当前用户档案")
@RequiredArgsConstructor
public class PlatformUserProfileEndpoint implements UserProfileEndpoint {

    private final PlatformCurrentUserProfileProvider currentUserProfileProvider;

    @Override
    public R<UserProfileVo> getCurrentProfile() {
        UserProfileVo profile = currentUserProfileProvider.currentProfile()
                .orElseThrow(() -> NexusException.build(UserProfileStatusCode.PROFILE_NOT_FOUND));
        String tokenRealm = TLC.securityRealm();
        if (tokenRealm != null && !tokenRealm.isBlank() && !tokenRealm.equalsIgnoreCase(profile.realm())) {
            throw NexusException.build(UserProfileStatusCode.PROFILE_REALM_MISMATCH);
        }
        return R.ok(profile);
    }
}
