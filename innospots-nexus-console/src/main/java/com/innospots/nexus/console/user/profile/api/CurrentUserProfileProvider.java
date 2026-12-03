package com.innospots.nexus.console.user.profile.api;

import java.util.Optional;

import com.innospots.nexus.console.user.profile.domain.vo.UserProfileVo;

/**
 * 提供当前登录用户档案的端口；由 portal 或 platform 实现。
 *
 * <p>实现方必须只使用请求上下文中的已认证主体，不得接受外部传入的用户 ID。</p>
 *
 * @author Smars
 * @date 2026/12/02
 */
public interface CurrentUserProfileProvider {

    /**
     * 读取当前登录用户的档案。
     *
     * @return 已认证主体的档案；未登录或用户不存在时返回空
     */
    Optional<UserProfileVo> currentProfile();
}
