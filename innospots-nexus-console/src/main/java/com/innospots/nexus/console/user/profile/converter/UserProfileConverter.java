package com.innospots.nexus.console.user.profile.converter;

import com.innospots.nexus.console.auth.domain.enums.SecurityRealm;
import com.innospots.nexus.console.user.admin.domain.entity.AdminUserEntity;
import com.innospots.nexus.console.user.portal.domain.entity.PortalUserEntity;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;

/**
 * 把各域用户实体映射为统一的 {@link UserProfileVo}。
 *
 * <p>两个域字段名不同（{@code portalUserId} / {@code adminUserId}、
 * {@code userName} / {@code loginName}），映射集中在此，避免实现方各写一份。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
public final class UserProfileConverter {

    private UserProfileConverter() {
    }

    /**
     * 映射租户域用户。
     *
     * <p>租户域用户没有 {@code securityRealm} 字段，安全域恒为
     * {@link SecurityRealm#TENANT}。</p>
     *
     * @param entity 租户域用户实体，可为 null
     * @return 统一档案；入参为 null 时返回 null
     */
    public static UserProfileVo fromPortalUser(PortalUserEntity entity) {
        if (entity == null) {
            return null;
        }
        return new UserProfileVo(
                entity.getPortalUserId(),
                entity.getUserName(),
                entity.getDisplayName(),
                entity.getEmail(),
                entity.getMobile(),
                entity.getAvatarKey(),
                SecurityRealm.TENANT.name(),
                entity.getStatus(),
                entity.getLanguage());
    }

    /**
     * 映射后台用户。
     *
     * <p>后台用户的安全域来自实体字段：{@code PLATFORM} 为运营平台账号，
     * {@code TENANT} 为租户侧后台账号。</p>
     *
     * @param entity 后台用户实体，可为 null
     * @return 统一档案；入参为 null 时返回 null
     */
    public static UserProfileVo fromAdminUser(AdminUserEntity entity) {
        if (entity == null) {
            return null;
        }
        return new UserProfileVo(
                entity.getAdminUserId(),
                entity.getLoginName(),
                entity.getDisplayName(),
                entity.getEmail(),
                entity.getMobile(),
                null,
                entity.realm().name(),
                entity.getStatus(),
                null);
    }
}
