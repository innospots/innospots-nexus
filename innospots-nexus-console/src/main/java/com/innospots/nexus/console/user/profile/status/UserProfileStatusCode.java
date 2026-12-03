package com.innospots.nexus.console.user.profile.status;

import com.innospots.nexus.base.i18n.I18nObject;
import com.innospots.nexus.base.status.StatusCategory;
import com.innospots.nexus.base.status.StatusCode;

/**
 * 当前用户档案域状态码（模块 {@code PRF}）。
 *
 * @author Smars
 * @date 2026/12/02
 */
public enum UserProfileStatusCode implements StatusCode {

    PROFILE_NOT_FOUND("0001", StatusCategory.RESOURCE_DATA, "User profile was not found", 404),

    AUTHENTICATION_REQUIRED("0002", StatusCategory.PERMISSION_SECURITY, "Authentication is required", 401),

    PROFILE_REALM_MISMATCH(
            "0003",
            StatusCategory.PERMISSION_SECURITY,
            "User profile does not belong to the current security realm",
            403);

    private static final String MODULE = "PRF";

    private final String localCode;
    private final StatusCategory category;
    private final I18nObject message;
    private final int httpStatusCode;

    UserProfileStatusCode(String localCode, StatusCategory category, String message, int httpStatusCode) {
        this.localCode = localCode;
        this.category = category;
        this.message = I18nObject.of("en", message, "zh", message);
        this.httpStatusCode = httpStatusCode;
    }

    @Override
    public String module() {
        return MODULE;
    }

    @Override
    public StatusCategory category() {
        return category;
    }

    @Override
    public String localCode() {
        return localCode;
    }

    @Override
    public I18nObject message() {
        return message;
    }

    @Override
    public I18nObject advice() {
        return I18nObject.of("en", "Sign in again or verify the account", "zh", "请重新登录或核对账号");
    }

    @Override
    public int httpStatusCode() {
        return httpStatusCode;
    }
}
