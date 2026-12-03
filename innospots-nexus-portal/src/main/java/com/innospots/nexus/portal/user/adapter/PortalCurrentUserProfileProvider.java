package com.innospots.nexus.portal.user.adapter;

import java.util.Optional;

import com.innospots.nexus.base.thread.TLC;
import com.innospots.nexus.console.user.portal.dao.PortalUserDao;
import com.innospots.nexus.console.user.profile.api.CurrentUserProfileProvider;
import com.innospots.nexus.console.user.profile.converter.UserProfileConverter;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;

/**
 * 租户域（portal）的当前用户档案提供者。
 *
 * <p>用户标识只从 {@link TLC} 的已认证主体解析，不接受外部传入，
 * 因此不存在越权读取其他用户档案的路径。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
public class PortalCurrentUserProfileProvider implements CurrentUserProfileProvider {

    private final PortalUserDao portalUserDao;

    /**
     * @param portalUserDao 租户域用户 DAO
     */
    public PortalCurrentUserProfileProvider(PortalUserDao portalUserDao) {
        this.portalUserDao = portalUserDao;
    }

    @Override
    public Optional<UserProfileVo> currentProfile() {
        String userId = TLC.getString(TLC.USER_ID);
        if (userId == null || userId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(UserProfileConverter.fromPortalUser(portalUserDao.selectById(userId)));
    }
}
