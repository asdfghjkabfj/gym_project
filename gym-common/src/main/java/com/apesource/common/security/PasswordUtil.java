package com.apesource.common.security;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * 密码工具：BCrypt 加盐哈希。
 *
 * <p>为什么明文存密码不能接受：数据库一旦泄露（导出、备份、SQL 注入），
 * 所有人的密码直接暴露，而且大家习惯多个网站用同一个密码，会连带泄露别处。
 * BCrypt 的特点：自带随机盐（同样的明文每次结果不同）、故意算得慢（可调强度，暴力破解成本高）。
 *
 * <p>这里额外做了「老数据兼容」：库里如果还是明文（不以 $2a$/$2b$ 开头），
 * 就用明文比对，并在登录成功后顺手升级成 BCrypt。
 * 这样存量数据不用停机改库，用户下一次登录就自动迁移完了。
 */
public final class PasswordUtil {

    /** 成本因子 10：单次计算约几十毫秒，登录无感，暴力破解又要多算几个数量级 */
    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(10);

    private PasswordUtil() {
    }

    /** 加密。返回值形如 $2a$10$xxxxx，长度 60，可以直接存 char/varchar(60) 以上 */
    public static String encode(String raw) {
        return ENCODER.encode(raw);
    }

    /** 判断库里存的是不是 BCrypt 格式（兼容老明文数据时用） */
    public static boolean isHashed(String stored) {
        return stored != null && (stored.startsWith("$2a$") || stored.startsWith("$2b$") || stored.startsWith("$2y$"));
    }

    /** 是不是需要升级（还是明文） */
    public static boolean needsUpgrade(String stored) {
        return stored != null && !isHashed(stored);
    }

    /**
     * 校验：raw 是用户这次输入的明文，stored 是库里存的那串。
     * BCrypt 不能用"加密后再比对字符串"（每次盐不同），必须用 matches 让算法自己比。
     */
    public static boolean matches(String raw, String stored) {
        if (raw == null || stored == null) {
            return false;
        }
        if (!isHashed(stored)) {
            return stored.equals(raw);   // 历史明文数据：先用明文比，登录后由调用方升级
        }
        return ENCODER.matches(raw, stored);
    }
}
