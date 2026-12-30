package com.apesource.gateway.filter;

import com.apesource.common.security.AuthConst;
import com.apesource.common.security.JwtUtil;
import io.jsonwebtoken.Claims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 网关统一鉴权（全局过滤器）。
 *
 * 为什么放在网关：所有外部流量只从 7000 进来，在这里拦一次，5 个服务不用各写一套。
 * 处理顺序：
 *   1. 白名单（登录/注册接口）和 OPTIONS 预检直接放行；
 *   2. 取 Authorization: Bearer xxx，没有或验签失败 -> 401；
 *   3. 需要店长权限的路径，角色不是 ADMIN -> 403；
 *   4. 比对 token 里的版本号和 Redis 里的当前版本，对不上说明这个号被禁用/改过密码，-> 401；
 *   5. 验签通过后，把用户 id / 角色写进 X-User-Id、X-User-Role 传给下游。
 *
 * 关键安全点：先删掉客户端自己塞进来的 X-User-Id / X-User-Role，再写我们解析出来的。
 * 否则任何人只要手写个 "X-User-Id: 1" 自称店长就能绕过鉴权。
 */
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(AuthGlobalFilter.class);

    /** 不需要 token 的路径：登录 + 自助注册（移动端和后台共用同一个登录接口） */
    private static final List<String> WHITE_LIST = List.of(
            "/api/member/login",
            "/api/member/register"
    );

    /** 只有店长能访问的路径前缀（PC 后台的功能） */
    private static final List<String> ADMIN_PREFIX = List.of(
            "/api/member/page",
            "/api/member/save",
            "/api/member/wallet/log",
            "/api/order/page",
            "/api/order/close-expired",
            "/api/order/finish-bookings",
            "/api/course/schedule/save",
            "/api/shop/product/admin",
            "/api/shop/product/save",
            // 分类管理：增删改都是店长操作，读接口 /api/shop/category/list 不在前缀里，会员也能看
            "/api/shop/category/admin",
            // 课包（套餐）管理：后台增删改，移动端读的是 /api/course/setmeal/list
            "/api/course/setmeal/admin",
            // 课程模板管理：新增/改/上下架/删除都是店长操作，移动端只读 /api/course/list
            "/api/course/admin"
    );

    /** 只有店长能访问的精确匹配（充值） */
    private static final String ADMIN_RECHARGE_SUFFIX = "/recharge";

    private final StringRedisTemplate redis;

    public AuthGlobalFilter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getPath().value();

        // 浏览器跨域预检不带 token，直接放行，否则 CORS 全挂
        if (HttpMethod.OPTIONS.equals(request.getMethod())) {
            return chain.filter(exchange);
        }
        if (WHITE_LIST.contains(path)) {
            return chain.filter(exchange);
        }

        String token = JwtUtil.fromHeader(request.getHeaders().getFirst(AuthConst.HEADER_AUTH));
        if (token == null || !JwtUtil.valid(token)) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, 401, "登录已失效，请重新登录");
        }

        Claims claims;
        try {
            claims = JwtUtil.parse(token);
        } catch (Exception e) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, 401, "登录已失效，请重新登录");
        }

        String uid = claims.getSubject();
        String role = claims.get("role") == null ? AuthConst.ROLE_MEMBER : claims.get("role").toString();

        if (needAdmin(path, request.getMethod()) && !AuthConst.ROLE_ADMIN.equals(role)) {
            return reject(exchange, HttpStatus.FORBIDDEN, 403, "没有权限访问后台接口");
        }

        int tokenVer = JwtUtil.version(claims);
        String verKey = AuthConst.TOKEN_VERSION_PREFIX + uid;

        // 版本号校验：JWT 是无状态的，签出去就管不住，所以把"当前版本"放在 Redis，
        // 禁用账号/改密码时会员服务把它 +1，这里对不上就让旧 token 立刻作废。
        // Redis 是同步客户端，丢到 boundedElastic 上跑，别占着 Netty 的事件循环线程；
        // 读失败（Redis 挂了）就降级按 0 处理并放行，不能让缓存把整个入口拖死。
        return Mono.fromCallable(() -> {
                    String v = redis.opsForValue().get(verKey);
                    return (v == null || v.isBlank()) ? "0" : v;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    log.warn("[鉴权] 读取 token 版本号失败，本次跳过版本校验：{}", e.getMessage());
                    return Mono.just("0");
                })
                .flatMap(current -> {
                    int cur;
                    try {
                        cur = Integer.parseInt(current);
                    } catch (NumberFormatException e) {
                        cur = 0;
                    }
                    if (tokenVer != cur) {
                        return reject(exchange, HttpStatus.UNAUTHORIZED, 401, "账号状态已变更，请重新登录");
                    }
                    // 先删客户端伪造的身份头，再写入验签后的真实身份
                    ServerHttpRequest mutated = request.mutate()
                            .headers(h -> {
                                h.remove(AuthConst.HEADER_USER_ID);
                                h.remove(AuthConst.HEADER_USER_ROLE);
                                h.add(AuthConst.HEADER_USER_ID, uid);
                                h.add(AuthConst.HEADER_USER_ROLE, role);
                            })
                            .build();
                    return chain.filter(exchange.mutate().request(mutated).build());
                });
    }

    private boolean needAdmin(String path, HttpMethod method) {
        for (String p : ADMIN_PREFIX) {
            if (path.startsWith(p)) {
                return true;
            }
        }
        // PUT /api/shop/product/{id}/stock、/{id}/status 这类改商品的操作也是后台专用
        if (HttpMethod.PUT.equals(method) && path.startsWith("/api/shop/product/")) {
            return true;
        }
        // 删除商品（DELETE /api/shop/product/{id}）同样是后台专用
        if (HttpMethod.DELETE.equals(method) && path.startsWith("/api/shop/product/")) {
            return true;
        }
        // 改会员状态（禁用/启用）同样是后台专用。GET /api/member/{id} 是会员看自己，不能误伤
        if (HttpMethod.PUT.equals(method) && path.startsWith("/api/member/") && path.endsWith("/status")) {
            return true;
        }
        // 编辑排课（PUT /api/course/schedule/{id}）——新增排课已在 ADMIN_PREFIX 里
        if (HttpMethod.PUT.equals(method) && path.startsWith("/api/course/schedule/")) {
            return true;
        }
        // 后台给会员开卡：POST /api/member/{id}/card。
        // 注意要排除 GET /api/member/{id}/cards（会员看自己的卡），方法不同所以不冲突
        if (HttpMethod.POST.equals(method) && path.startsWith("/api/member/") && path.endsWith("/card")) {
            return true;
        }
        // 钱包：/api/member/{id}/wallet/recharge 只有店长能充；
        // /api/member/wallet/pay、/wallet/refund 是服务间内部调用，正常不经过网关，这里也限成店长，
        // 免得会员拿别人的 memberId 从网关走一遍把别人的钱扣掉
        if (HttpMethod.POST.equals(method) && path.startsWith("/api/member/") && path.endsWith("/wallet/recharge")) {
            return true;
        }
        if (HttpMethod.POST.equals(method) && path.startsWith("/api/member/wallet/")) {
            return true;
        }
        // 订单退款：POST /api/order/{id}/refund，只有店长能退钱
        if (HttpMethod.POST.equals(method) && path.startsWith("/api/order/") && path.endsWith("/refund")) {
            return true;
        }
        // 给会员卡充值（顺带覆盖 /card/{id}/refund-amount？不会——那个是 Feign 内部调用不走网关）
        return path.startsWith("/api/member/card/") && path.endsWith(ADMIN_RECHARGE_SUFFIX);
    }

    private Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, int code, String message) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":" + code + ",\"message\":\"" + message + "\",\"data\":null}";
        DataBuffer buffer = exchange.getResponse().bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        // 要比 Sentinel 的 -50 更靠前：先验证身份，再谈限流
        return -100;
    }
}
