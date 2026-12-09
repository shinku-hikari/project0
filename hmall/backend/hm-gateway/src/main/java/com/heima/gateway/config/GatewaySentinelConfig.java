package com.heima.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiDefinition;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPathPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.GatewayApiDefinitionManager;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import org.springframework.context.annotation.Configuration;

import javax.annotation.PostConstruct;
import java.util.HashSet;
import java.util.Set;

/**
 * 网关限流配置：为下单和支付接口设置默认 QPS 规则。
 */
@Configuration
public class GatewaySentinelConfig {

    /**
     * 应用启动后加载默认规则。
     */
    // 【新增】@PostConstruct：Bean 初始化完成后执行，用于向 Sentinel 注册 API 定义和限流规则。
    @PostConstruct
    public void init() {
        initCustomizedApis();
        initGatewayRules();
    }

    /**
     * 定义按路径前缀匹配的 API 分组。
     */
    private void initCustomizedApis() {
        Set<ApiPredicateItem> orderItems = new HashSet<>();
        // 【新增】ApiPathPredicateItem：按 URL 前缀匹配请求，
        // URL_MATCH_STRATEGY_PREFIX 表示 /orders/** 这种前缀匹配。
        orderItems.add(new ApiPathPredicateItem()
                .setPattern("/orders/**")
                .setMatchStrategy(SentinelGatewayConstants.URL_MATCH_STRATEGY_PREFIX));

        Set<ApiPredicateItem> payItems = new HashSet<>();
        payItems.add(new ApiPathPredicateItem()
                .setPattern("/pay-orders/**")
                .setMatchStrategy(SentinelGatewayConstants.URL_MATCH_STRATEGY_PREFIX));

        Set<ApiDefinition> definitions = new HashSet<>();
        definitions.add(new ApiDefinition("order-api").setPredicateItems(orderItems));
        definitions.add(new ApiDefinition("pay-api").setPredicateItems(payItems));
        GatewayApiDefinitionManager.loadApiDefinitions(definitions);
    }

    /**
     * 加载网关限流规则。
     */
    private void initGatewayRules() {
        Set<GatewayFlowRule> rules = new HashSet<>();
        // 【新增】GatewayFlowRule：网关层 QPS 限流，count 为每秒允许请求数。
        // 下单 20 QPS、支付 10 QPS，可按压测结果调整。
        rules.add(new GatewayFlowRule("order-api").setCount(20).setIntervalSec(1));
        rules.add(new GatewayFlowRule("pay-api").setCount(10).setIntervalSec(1));
        GatewayRuleManager.loadRules(rules);
    }
}
