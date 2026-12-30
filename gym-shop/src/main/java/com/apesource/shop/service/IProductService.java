package com.apesource.shop.service;

import com.apesource.common.PageResult;
import com.apesource.shop.domain.Product;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface IProductService extends IService<Product> {

    /** 商品列表（category 为空则查全部在售） */
    List<Product> listOnSale(Integer category);

    /** 后台商品分页：在售和已下架的都要看得到，按名称/描述模糊搜 */
    PageResult<Product> pageForAdmin(long page, long size, Integer category, String keyword);

    /** 扣库存：stock - num，条件 stock >= num，扣不动就抛业务异常 */
    void deductStock(Long productId, int num);

    /** 回补库存（取消订单 / 事务回滚时用） */
    void refundStock(Long productId, int num);

    /** 后台改库存（直接设为某值） */
    void updateStock(Long productId, Integer stock);

    /** 后台编辑商品资料（名称/分类/价格/描述；库存和上下架有专门的接口，这里不碰） */
    void updateInfo(Long productId, Product form);

    /** 后台上下架 */
    void changeStatus(Long productId, Integer status);

    /**
     * 后台删除商品（逻辑删除，不是真删行）。
     * 真删会把历史订单里的商品引用打断，所以只把 deleted 置 1，查询层自动过滤。
     */
    void removeProduct(Long productId);
}
