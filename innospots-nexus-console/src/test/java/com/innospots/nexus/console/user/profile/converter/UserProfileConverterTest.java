package com.innospots.nexus.console.user.profile.converter;

import org.junit.jupiter.api.Test;

import com.innospots.nexus.console.user.admin.domain.entity.AdminUserEntity;
import com.innospots.nexus.console.user.portal.domain.entity.PortalUserEntity;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户实体到统一档案的映射测试。
 */
class UserProfileConverterTest {

    @Test
    void mapsPortalUserWithTenantRealm() {
        PortalUserEntity entity = new PortalUserEntity();
        entity.setPortalUserId("TUS001");
        entity.setUserName("alice");
        entity.setDisplayName("Alice");
        entity.setEmail("alice@example.com");
        entity.setMobile("13800000000");
        entity.setAvatarKey("avatar/alice.png");
        entity.setStatus("ACTIVE");
        entity.setLanguage("zh-CN");

        UserProfileVo vo = UserProfileConverter.fromPortalUser(entity);

        assertThat(vo.userId()).isEqualTo("TUS001");
        assertThat(vo.loginName()).isEqualTo("alice");
        assertThat(vo.displayName()).isEqualTo("Alice");
        assertThat(vo.email()).isEqualTo("alice@example.com");
        assertThat(vo.mobile()).isEqualTo("13800000000");
        assertThat(vo.avatarKey()).isEqualTo("avatar/alice.png");
        // 租户域用户没有 securityRealm 字段，恒为 TENANT。
        assertThat(vo.realm()).isEqualTo("TENANT");
        assertThat(vo.status()).isEqualTo("ACTIVE");
        assertThat(vo.locale()).isEqualTo("zh-CN");
    }

    @Test
    void mapsAdminUserKeepingEntityRealm() {
        AdminUserEntity entity = new AdminUserEntity();
        entity.setAdminUserId("ADM001");
        entity.setLoginName("operator");
        entity.setDisplayName("Operator");
        entity.setEmail("op@example.com");
        entity.setMobile("13900000000");
        entity.setStatus("ACTIVE");
        entity.setSecurityRealm("PLATFORM");

        UserProfileVo vo = UserProfileConverter.fromAdminUser(entity);

        assertThat(vo.userId()).isEqualTo("ADM001");
        assertThat(vo.loginName()).isEqualTo("operator");
        // 后台用户没有头像与语言字段。
        assertThat(vo.avatarKey()).isNull();
        assertThat(vo.locale()).isNull();
        assertThat(vo.realm()).isEqualTo("PLATFORM");
    }

    @Test
    void adminRealmFallsBackToPlatformWhenBlank() {
        AdminUserEntity entity = new AdminUserEntity();
        entity.setAdminUserId("ADM002");
        entity.setLoginName("legacy");
        entity.setSecurityRealm(null);

        assertThat(UserProfileConverter.fromAdminUser(entity).realm()).isEqualTo("PLATFORM");
    }

    @Test
    void returnsNullForNullInput() {
        assertThat(UserProfileConverter.fromPortalUser(null)).isNull();
        assertThat(UserProfileConverter.fromAdminUser(null)).isNull();
    }
}
