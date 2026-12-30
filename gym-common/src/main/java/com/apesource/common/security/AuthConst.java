package com.apesource.common.security;

/**
 * 认证相关的常量，网关和各服务共用一份，避免"网关写 X-User-Id、服务读 X-UserId"这种低级错位。
 */
public final class AuthConst {

    private AuthConst() {
    }

    /** 客户端带的令牌头，格式：Bearer xxx.yyy.zzz */
    public static final String HEADER_AUTH = "Authorization";
    public static final String BEARER = "Bearer ";

    /** 网关验签通过后，把身份塞进这两个头往下游传 */
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_ROLE = "X-User-Role";

    /** 店长（能进后台） */
    public static final String ROLE_ADMIN = "ADMIN";
    /** 普通会员（只能看自己的数据） */
    public static final String ROLE_MEMBER = "MEMBER";

    /**
     * token 版本号在 Redis 里的 key 前缀，完整的 key 是 前缀 + memberId。
     * 会员服务负责写（禁用、改密码时 +1），网关负责读并和 token 里的 ver 比对。
     */
    public static final String TOKEN_VERSION_PREFIX = "gym:member:token:ver:";
}
