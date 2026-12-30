package com.apesource.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiDefinition;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPathPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.GatewayApiDefinitionManager;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.BlockRequestHandler;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.ServerResponse;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 网关限流规则。
 *
 * 三个概念先说清楚：
 * - 资源（resource）：被限流的东西。网关这里可以按"路由 id"限（gym-order 这条路由），
 *   也可以按"路径"限（/api/member/login 这个具体接口）。
 * - 规则（rule）：QPS 多少、按秒还是按分钟、超了怎么办。
 * - 阻塞处理（block handler）：被限之后返回什么。不写默认返回一句英文，前端不好处理，
 *   所以这里统一返回 Result 风格的 JSON。
 *
 * 规则写在代码里而不是只在控制台点点点，好处是重启不丢、排查时能直接看到规则；
 * 控制台连上以后仍然可以临时改，改完立刻生效（内存态，重启回到这里的默认值）。
 */
@Configuration
public class SentinelGatewayConfig {

    @PostConstruct
    public void init() {
        initBlockHandler();
        initGatewayRules();
    }

    /** 被限流时返回的 JSON，跟各服务的 Result 保持一致，前端不用写两套判断 */
    private void initBlockHandler() {
        BlockRequestHandler handler = (exchange, throwable) -> ServerResponse
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_JSON)
                .body(BodyInserters.fromValue(
                        "{\"code\":429,\"message\":\"请求太频繁，请稍后再试（网关限流）\",\"data\":null}"));
        GatewayCallbackManager.setBlockHandler(handler);
    }

    private void initGatewayRules() {
        // 这个版本的 loadRules(Set) 只收 Set，用 LinkedHashSet 保持添加顺序，和 List 一样好读
        Set<GatewayFlowRule> rules = new LinkedHashSet<>();

        // ① 按路由限：四条路由各 5 QPS，够正常页面用，压测时立刻能看出效果
        rules.add(new GatewayFlowRule("gym-member")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_ROUTE_ID)
                .setCount(5)
                .setIntervalSec(1));
        rules.add(new GatewayFlowRule("gym-course")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_ROUTE_ID)
                .setCount(5)
                .setIntervalSec(1));
        rules.add(new GatewayFlowRule("gym-shop")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_ROUTE_ID)
                .setCount(5)
                .setIntervalSec(1));
        rules.add(new GatewayFlowRule("gym-order")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_ROUTE_ID)
                .setCount(5)
                .setIntervalSec(1));
        rules.add(new GatewayFlowRule("gym-training")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_ROUTE_ID)
                .setCount(5)
                .setIntervalSec(1));

        // ② 按接口限：登录这种"会被撞库"的接口单独收紧到 1 QPS
        Set<ApiDefinition> apiDefinitions = new HashSet<>();
        Set<ApiPredicateItem> loginItems = new HashSet<>();
        loginItems.add(new ApiPathPredicateItem().setPattern("/api/member/login"));
        apiDefinitions.add(new ApiDefinition("gym-login-api").setPredicateItems(loginItems));
        GatewayApiDefinitionManager.loadApiDefinitions(apiDefinitions);

        rules.add(new GatewayFlowRule("gym-login-api")
                .setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_CUSTOM_API_NAME)
                .setCount(1)
                .setIntervalSec(1));

        GatewayRuleManager.loadRules(rules);
    }
}
