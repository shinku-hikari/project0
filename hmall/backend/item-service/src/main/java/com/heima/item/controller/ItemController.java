package com.heima.item.controller;


import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.heima.common.domain.PageDTO;
import com.heima.common.domain.PageQuery;
import com.heima.common.utils.BeanUtils;
import com.heima.dto.OrderDetailDTO;
import com.heima.item.domain.dto.ItemDTO;
import com.heima.item.domain.po.Item;
import com.heima.item.service.IItemService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Api(tags = "商品管理相关接口")
@RestController
@RequestMapping("/items")
@RequiredArgsConstructor
public class ItemController {

    private final IItemService itemService;

    @ApiOperation("分页查询商品")
    @GetMapping("/page")
    public PageDTO<ItemDTO> queryItemByPage(PageQuery query) {
        // 1.分页查询
        Page<Item> result = itemService.page(query.toMpPage("update_time", false));
        // 2.封装并返回
        return PageDTO.of(result, ItemDTO.class);
    }

    @ApiOperation("根据id批量查询商品")
    @GetMapping
    public List<ItemDTO> queryItemByIds(@RequestParam("ids") List<Long> ids){
        return itemService.queryItemByIds(ids);
    }

    @ApiOperation("根据id查询商品")
    @GetMapping("{id}")
    public ItemDTO queryItemById(@PathVariable("id") Long id) {
        // 【修改】原实现直接 getById，绕过了多级缓存；改为调用 queryItemById。
        return itemService.queryItemById(id);
    }

    @ApiOperation("新增商品")
    @PostMapping
    public void saveItem(@RequestBody ItemDTO item) {
        // 新增
        itemService.save(BeanUtils.copyBean(item, Item.class));
    }

    @ApiOperation("更新商品状态")
    @PutMapping("/status/{id}/{status}")
    public void updateItemStatus(@PathVariable("id") Long id, @PathVariable("status") Integer status){
        Item item = new Item();
        item.setId(id);
        item.setStatus(status);
        itemService.updateById(item);
    }

    @ApiOperation("更新商品")
    @PutMapping
    public void updateItem(@RequestBody ItemDTO item) {
        // 不允许修改商品状态，所以强制设置为null，更新时，就会忽略该字段
        item.setStatus(null);
        // 更新
        itemService.updateById(BeanUtils.copyBean(item, Item.class));
    }

    @ApiOperation("根据id删除商品")
    @DeleteMapping("{id}")
    public void deleteItemById(@PathVariable("id") Long id) {
        itemService.removeById(id);
    }

    @ApiOperation("批量扣减库存")
    @PutMapping("/stock/deduct")
    public void deductStock(@RequestParam("orderId") Long orderId,
                            @RequestBody List<OrderDetailDTO> items){
        // 【修改】传入订单 id，item-service 用库存流水保证幂等。
        itemService.deductStock(orderId, items);
    }

    @ApiOperation("批量返还库存")
    @PutMapping("/stock/restore")
    public void restoreStock(@RequestParam("orderId") Long orderId,
                             @RequestBody List<OrderDetailDTO> items){
        // 【修改】关单补偿接口，传入订单 id 防止重复返还。
        itemService.restoreStock(orderId, items);
    }


}
