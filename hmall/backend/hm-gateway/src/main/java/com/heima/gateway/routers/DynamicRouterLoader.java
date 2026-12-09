package com.heima.gateway.routers;

import cn.hutool.json.JSONUtil;
import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import com.heima.common.utils.CollUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionWriter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import javax.annotation.PostConstruct;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

@Slf4j
@Component
@RequiredArgsConstructor
public class DynamicRouterLoader {
    private final NacosConfigManager nacosConfigManager;//自动装配,底层已经有了bean类,用于获取nacosService
    private final RouteDefinitionWriter writer; //输出流,用于更新路由
    private final String dataId = "gateway-routes.json";
    private final String group = "DEFAULT_GROUP";
    private final Set<String> records=new HashSet() ;

    @PostConstruct //此注解用于在类构建后执行所注解方法
    public void load() throws NacosException {
        // 1.获取nacos的配置服务
        ConfigService configService = nacosConfigManager.getConfigService();
        // 2.通过传入的变量,获取相对应的获取配置信息
        String content = configService.getConfigAndSignListener(dataId, group, 5000, new Listener() {
                    //Spring Boot Gateway 应用向 Nacos 注册一个配置监听器。
            @Override
            public Executor getExecutor() {
                return null;
            }
            @Override
            public void receiveConfigInfo(String s) {
                UpdateConfigInfo(s);
            }
        }
                );
            UpdateConfigInfo(content);
        log.info("获取配置信息：{}", content);
    }

    //监听路由变更,重新进行配置
    public void UpdateConfigInfo(String content) {
        log.debug("监听到路由配置变更，{}", content);
        List<RouteDefinition> list = JSONUtil.toList(content, RouteDefinition.class);
        for (String dateId : records)
        {
            writer.delete(Mono.just(dateId)).subscribe();//谨记需要subscribe订阅才能执行
        }//删除路由表数据
        records.clear();//清除缓存的路由表数据
        if (CollUtils.isEmpty(list)) {
            // 无新路由配置，直接结束
            return;
        }
        for (RouteDefinition routeDefinition : list){
            writer.save(Mono.just(routeDefinition)).subscribe();//谨记需要subscribe订阅才能执行
            records.add(routeDefinition.getId());//缓存新的路由表数据
        }//添加路由表数据
    }
}
