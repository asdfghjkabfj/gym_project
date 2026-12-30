package com.apesource.ai.tools;

/**
 * 把当前请求的登录身份 / JWT 传到 @Tool 方法里（同步调用，同线程执行）。
 * controller 调模型前 set，结束后 finally clear；
 * 工具再带着这份 token 去调网关，身份只认网关验签后的 uid，模型无法伪造 memberId 查别人的数据。
 */
public final class ToolContextHolder {

    private static final ThreadLocal<Context> HOLDER = new ThreadLocal<>();

    private ToolContextHolder() {
    }

    public static void set(String token, Long userId, String role) {
        HOLDER.set(new Context(token, userId, role));
    }

    public static String token() {
        Context c = HOLDER.get();
        return c == null ? null : c.token;
    }

    public static Long userId() {
        Context c = HOLDER.get();
        return c == null ? null : c.userId;
    }

    public static String role() {
        Context c = HOLDER.get();
        return c == null ? null : c.role;
    }

    public static void clear() {
        HOLDER.remove();
    }

    public static final class Context {
        public final String token;
        public final Long userId;
        public final String role;

        public Context(String token, Long userId, String role) {
            this.token = token;
            this.userId = userId;
            this.role = role;
        }
    }
}