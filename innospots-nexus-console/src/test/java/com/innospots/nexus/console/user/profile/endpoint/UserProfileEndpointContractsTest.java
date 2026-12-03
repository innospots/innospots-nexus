package com.innospots.nexus.console.user.profile.endpoint;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.Test;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;
import com.innospots.nexus.core.endpoint.grant.EndpointGrant;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 当前用户档案契约测试。
 */
class UserProfileEndpointContractsTest {

    @Test
    void endpointIsInterfaceWithoutClassLevelPath() {
        assertThat(UserProfileEndpoint.class.isInterface()).isTrue();
        // 类级 @Path 由实现方绑定：portal 与 platform 使用各自前缀。
        assertThat(UserProfileEndpoint.class.getAnnotation(Path.class)).isNull();
    }

    @Test
    void exposesOnlyGetForCurrentProfile() throws NoSuchMethodException {
        Method method = UserProfileEndpoint.class.getMethod("getCurrentProfile");
        assertThat(method.getAnnotation(GET.class)).isNotNull();
        assertThat(method.getReturnType()).isEqualTo(R.class);
        // 无请求参数：用户标识必须来自认证上下文，不能由调用方指定。
        assertThat(method.getParameterCount()).isZero();
        assertThat(UserProfileEndpoint.class.getDeclaredMethods()).hasSize(1);
    }

    @Test
    void currentProfileOnlyRequiresAuthentication() throws NoSuchMethodException {
        Method method = UserProfileEndpoint.class.getMethod("getCurrentProfile");
        EndpointGrant grant = method.getAnnotation(EndpointGrant.class);

        assertThat(grant).isNotNull();
        assertThat(grant.action()).isEqualTo(EndpointGrantAction.READ);
        assertThat(grant.name()).isEqualTo("user.profile.get");
        // 看自己的档案不应再要求额外功能权限。
        assertThat(grant.ignorePermission()).isTrue();
        assertThat(grant.ignoreAuth()).isFalse();
    }

    @Test
    void profileViewIsImmutableRecordWithUnifiedFieldNames() {
        assertThat(UserProfileVo.class.isRecord()).isTrue();
        assertThat(Arrays.stream(UserProfileVo.class.getRecordComponents())
                .map(RecordComponent::getName))
                .containsExactly(
                        "userId",
                        "loginName",
                        "displayName",
                        "email",
                        "mobile",
                        "avatarKey",
                        "realm",
                        "status",
                        "locale");
    }
}
