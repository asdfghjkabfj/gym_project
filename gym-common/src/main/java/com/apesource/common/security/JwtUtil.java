package com.apesource.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;

/**
 * JWT 工具：签发 + 校验。
 *
 * 为什么用 JWT 而不是 Session：
 *   服务拆成 5 个，Session 要共享（Redis session），内部 Feign 调用也没有会话上下文；
 *   JWT 是自包含的，token 里就写了"我是谁、什么角色、什么时候过期"，谁拿到都能自己验签，不查库。
 *
 * 组成三段：header.payload.signature
 *   payload 里放 sub(用户id)、role(角色)、nick(昵称)、iat/exp(签发/过期时间)。
 *   payload 只是 base64，不是加密，所以密码这类信息绝对不能放进去。
 */
public final class JwtUtil {

    private JwtUtil() {
    }

    /**
     * 密钥。HS256 要求至少 256 bit（32 字节），这里给了 56 个字符，够。
     * 真实项目应该从配置中心/环境变量读，不要写死在代码里——生产环境应从配置中心或环境变量读取。
     */
    private static final String SECRET = "gym-project-jwt-secret-key-2026-apesource-0123456789abcd";
    private static final Key KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    /** 有效期 7 天（毫秒）。前后端分离项目里通常再配一个 refreshToken，本项目简化成一个。 */
    private static final long EXPIRE_MS = 7L * 24 * 60 * 60 * 1000;

    public static String create(Long userId, String role, String nickname) {
        return create(userId, role, nickname, 0);
    }

    /**
     * 带 token 版本号签发。
     *
     * 为什么要版本号：JWT 是无状态的，签出去就管不住——后台把某个会员"禁用"了，
     * 他手里那张 7 天有效期的 token 依然能验签通过。
     * 所以在 payload 里带一个 ver，禁用账号/改密码时把 Redis 里的版本 +1，
     * 网关每次请求比对 token.ver 和当前版本，对不上就 401，旧 token 立刻作废。
     */
    public static String create(Long userId, String role, String nickname, int version) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setSubject(String.valueOf(userId))
                .claim("role", role)
                .claim("nick", nickname)
                .claim("ver", version)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + EXPIRE_MS))
                .signWith(KEY, SignatureAlgorithm.HS256)
                .compact();
    }

    /** 取 token 里的版本号；老 token 没有这个字段就按 0 算 */
    public static int version(Claims claims) {
        Object v = claims.get("ver");
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v != null) {
            try {
                return Integer.parseInt(v.toString());
            } catch (NumberFormatException ignore) {
                return 0;
            }
        }
        return 0;
    }

    /**
     * 解析并校验签名与过期时间。
     * 校验失败（被篡改、过期、格式不对）一律抛 JwtException，由调用方转成 401。
     */
    public static Claims parse(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(KEY)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    /** 只判断能不能用，不关心内容 */
    public static boolean valid(String token) {
        try {
            parse(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public static Long userId(String token) {
        return Long.valueOf(parse(token).getSubject());
    }

    public static String role(String token) {
        Object r = parse(token).get("role");
        return r == null ? AuthConst.ROLE_MEMBER : r.toString();
    }

    /** 从 "Bearer xxx" 里把 xxx 剥出来；不是这个格式就返回 null */
    public static String fromHeader(String authorization) {
        if (authorization == null) {
            return null;
        }
        String h = authorization.trim();
        if (!h.startsWith(AuthConst.BEARER)) {
            return null;
        }
        String token = h.substring(AuthConst.BEARER.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
