package com.innospots.nexus.console.user.profile.domain.vo;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * 当前登录用户的统一档案读模型。
 *
 * <p>跨安全域的公共形状：租户域用户（portal）与后台用户（admin）都归一到这里，
 * 差异字段不进入本类型，避免契约退化为无约束的扩展包。</p>
 *
 * <p>字段命名统一使用 {@code userId} / {@code loginName}，
 * 由各域实现负责从自身实体映射（例如 admin 的 {@code adminUserId} / {@code loginName}）。</p>
 *
 * @param userId      安全域内的用户标识符
 * @param loginName   唯一登录名
 * @param displayName 界面展示名称
 * @param email       邮箱地址
 * @param mobile      手机号
 * @param avatarKey   头像存储键
 * @param realm       归属安全域：{@code PLATFORM} 或 {@code TENANT}
 * @param status      生命周期状态名
 * @param locale      界面语言，例如 {@code zh-CN}
 * @author Smars
 * @date 2026/12/02
 */
@Schema(name = "UserProfileVo", description = "当前登录用户档案")
public record UserProfileVo(
        @Schema(description = "用户 ID", required = true)
        String userId,
        @Schema(description = "登录名", required = true)
        String loginName,
        @Schema(description = "显示名称")
        String displayName,
        @Schema(description = "邮箱", format = "email")
        String email,
        @Schema(description = "手机号")
        String mobile,
        @Schema(description = "头像存储键")
        String avatarKey,
        @Schema(description = "归属安全域", required = true, examples = {"PLATFORM", "TENANT"})
        String realm,
        @Schema(description = "生命周期状态", examples = {"ACTIVE"})
        String status,
        @Schema(description = "界面语言", examples = {"zh-CN"})
        String locale
) {
}
