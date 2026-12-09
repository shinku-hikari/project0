package com.heima.item.service;

import cn.hutool.json.JSONUtil;
import com.heima.common.utils.BeanUtils;
import com.heima.item.domain.dto.ItemDoc;
import com.heima.item.domain.po.Item;
import com.heima.item.mapper.ItemMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.common.xcontent.XContentType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 商品索引同步服务：异步把商品最新状态写入 Elasticsearch。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ItemIndexService {

    private final ItemMapper itemMapper;
    private final RestHighLevelClient restHighLevelClient;

    /**
     * 异步同步指定商品到 ES。
     */
    // 【新增】@Async：把方法提交到 itemIndexExecutor 线程池执行。
    // 调用方会立即返回，ES 慢或不可用不会阻塞库存事务。
    @Async("itemIndexExecutor")
    public void syncAsync(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        try {
            List<Item> items = itemMapper.selectBatchIds(ids).stream()
                    .filter(item -> Objects.equals(item.getStatus(), 1))
                    .collect(Collectors.toList());
            if (items.isEmpty()) {
                return;
            }
            // 【新增】BulkRequest：一次请求写入多条文档，减少网络开销。
            BulkRequest bulkRequest = new BulkRequest();
            for (Item item : items) {
                bulkRequest.add(new IndexRequest("items")
                        .id(item.getId().toString())
                        .source(JSONUtil.toJsonStr(BeanUtils.copyBean(item, ItemDoc.class)), XContentType.JSON));
            }
            restHighLevelClient.bulk(bulkRequest, RequestOptions.DEFAULT);
        } catch (Exception e) {
            // 异步任务失败只记录日志，后续可通过全量重建或补偿任务修复。
            log.error("异步同步商品索引失败，ids={}", ids, e);
        }
    }
}
