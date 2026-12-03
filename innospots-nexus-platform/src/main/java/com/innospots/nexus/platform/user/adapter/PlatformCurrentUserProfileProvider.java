package com.innospots.nexus.platform.user.adapter;

import java.util.Optional;

import com.innospots.nexus.base.thread.TLC;
import com.innospots.nexus.console.user.admin.dao.AdminUserDao;
import com.innospots.nexus.console.user.admin.domain.entity.AdminUserEntity;
import com.innospots.nexus.console.user.profile.api.CurrentUserProfileProvider;
import com.innospots.nexus.console.user.profile.converter.UserProfileConverter;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;

/**
 * 运营管理平台（platform）的当前用户档案提供者。
 *
 * <p>{@code nx_admin_user} 同时容纳 {@code PLATFORM} 与 {@code TENANT} 两种安全域账号，
 * 这里按实体实际的安全域返回，不做硬性限制。跨域取档的拦截由调用方
 * （{@code PlatformUserProfileEndpoint}）负责。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
public class PlatformCurrentUserProfileProvider implements CurrentUserProfileProvider {

    private final AdminUserDao adminUserDao;

    /**
     * @param adminUserDao 后台用户 DAO
     */
    public PlatformCurrentUserProfileProvider(AdminUserDao adminUserDao) {
        this.adminUserDao = adminUserDao;
    }

    @Override
    public Optional<UserProfileVo> currentProfile() {
        String userId = TLC.getString(TLC.USER_ID);
        if (userId == null || userId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(UserProfileConverter.fromAdminUser(findEntity(userId)));
    }

    /**
     * 读取当前主体的后台用户实体。
     *
     * @param userId 已认证后台用户标识
     * @return 实体；不存在时为 null
     */
    AdminUserEntity findEntity(String userId) {
        return adminUserDao.selectById(userId);
    }
}
