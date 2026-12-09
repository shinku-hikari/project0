package com.heima.item.config;

import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Elasticsearch 配置：提供全局共享的 RestHighLevelClient。
 */
@Configuration
public class ElasticsearchConfig {

    @Value("${hm.es.host:192.168.193.131}")
    private String host;

    @Value("${hm.es.port:9200}")
    private int port;

    /**
     * 创建 ES 高级客户端。
     */
    // 【新增】Bean(destroyMethod = "close")：应用关闭时自动关闭 ES 连接。
    @Bean(destroyMethod = "close")
    public RestHighLevelClient restHighLevelClient() {
        return new RestHighLevelClient(RestClient.builder(new HttpHost(host, port)));
    }
}
