package com.heima.item;

import cn.hutool.json.JSONUtil;
import com.heima.item.domain.dto.ItemDoc;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpHost;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.index.query.BoolQueryBuilder;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.search.SearchHit;
import org.elasticsearch.search.SearchHits;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;

@Slf4j
public class estest {
    private RestHighLevelClient  restHighLevelClient;
    @BeforeEach
    public void init(){
        restHighLevelClient = new RestHighLevelClient(RestClient.builder(
                new HttpHost("192.168.193.131",9200)
        ));
    }
    @AfterEach
    public void close(){
        if (restHighLevelClient != null){
            try {
                restHighLevelClient.close();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    @Test
    public void print(){
        log.info("1112");
        System.out.println(this.restHighLevelClient);
    }

    //插入数据
//    @Test
//    public void setItem() throws IOException {
//        int pageNo = 1,pageSize=500;
//        while (true){
//            Page<Item> eq = itemService.lambdaQuery().eq(Item::getStatus, 1).page(new Page<Item>(pageNo, pageSize));
//            List<Item> list = eq.getRecords();
//            BulkRequest request = new BulkRequest();
//            if (list.isEmpty()){
//                break;
//            }
//            for (Item item : list){
//                ItemDoc itemDoc =BeanUtil.copyProperties(item, ItemDoc.class);
//                request.add(
//                        new IndexRequest("item").id(item.getId().toString()).
//                        source(JSONUtil.toJsonStr(itemDoc), XContentType.JSON)
//                );
//            }
//            restHighLevelClient.bulk(request, RequestOptions.DEFAULT);
//            pageNo++;
//        }
//    }

    @Test
    public void query() throws IOException {
        SearchRequest request = new SearchRequest("item");
        request.source().query(QueryBuilders.matchQuery("name","脱脂牛奶"));
        BoolQueryBuilder boolQueryBuilder = QueryBuilders.boolQuery();
        boolQueryBuilder.filter(QueryBuilders.termQuery("brand","德亚"));
        boolQueryBuilder.filter(QueryBuilders.rangeQuery("price").lt(30000));
        request.source().query(boolQueryBuilder);
        SearchResponse searchResponse = restHighLevelClient.search(request, RequestOptions.DEFAULT);
        SearchHits hits = searchResponse.getHits();
        long total = hits.getTotalHits().value;
        System.out.println(total);
        for (SearchHit hit : hits.getHits()) {
            ItemDoc itemDoc = JSONUtil.toBean(hit.getSourceAsString(), ItemDoc.class);
            System.out.println(itemDoc);
        }
    }
}
