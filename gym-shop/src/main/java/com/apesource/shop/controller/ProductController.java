package com.apesource.shop.controller;

import com.apesource.common.PageResult;
import com.apesource.common.Result;
import com.apesource.shop.domain.Product;
import com.apesource.shop.service.IProductService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/product")
public class ProductController {

    private final IProductService productService;

    public ProductController(IProductService productService) {
        this.productService = productService;
    }

    /** 商品列表（移动端） */
    @GetMapping("/list")
    public Result<List<Product>> list(@RequestParam(required = false) Integer category) {
        return Result.ok(productService.listOnSale(category));
    }

    /** 商品详情 */
    @GetMapping("/{id}")
    public Result<Product> detail(@PathVariable Long id) {
        return Result.ok(productService.getById(id));
    }

    /** 扣库存——订单服务远程调用 */
    @PostMapping("/deduct")
    public Result<Void> deduct(@RequestParam Long productId, @RequestParam int num) {
        productService.deductStock(productId, num);
        return Result.ok();
    }

    /** 回补库存 */
    @PostMapping("/refund")
    public Result<Void> refund(@RequestParam Long productId, @RequestParam int num) {
        productService.refundStock(productId, num);
        return Result.ok();
    }

    /** 后台：商品分页（在售 + 已下架都能看到） */
    @GetMapping("/admin/page")
    public Result<PageResult<Product>> adminPage(@RequestParam(defaultValue = "1") long page,
                                                @RequestParam(defaultValue = "10") long size,
                                                @RequestParam(required = false) Integer category,
                                                @RequestParam(required = false) String keyword) {
        return Result.ok(productService.pageForAdmin(page, size, category, keyword));
    }

    /** 后台：新增商品（上架） */
    @PostMapping("/save")
    public Result<Product> save(@RequestBody Product product) {
        if (product.getStatus() == null) product.setStatus(1);
        if (product.getStock() == null) product.setStock(0);
        productService.save(product);
        return Result.ok(product);
    }

    /**
     * 后台：编辑商品资料（名称/分类/价格/描述）。
     * 走 PUT /product/{id}，网关的 ADMIN 规则里 "PUT /api/shop/product/**" 已覆盖，天然只有店长能调。
     */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody Product form) {
        productService.updateInfo(id, form);
        return Result.ok();
    }

    /** 后台：改库存 */
    @PutMapping("/{id}/stock")    public Result<Void> updateStock(@PathVariable Long id, @RequestParam Integer stock) {
        productService.updateStock(id, stock);
        return Result.ok();
    }

    /** 后台：上下架 */
    @PutMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id, @RequestParam Integer status) {
        productService.changeStatus(id, status);
        return Result.ok();
    }

    /** 后台：删除商品（逻辑删除，历史订单不受影响） */
    @org.springframework.web.bind.annotation.DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        productService.removeProduct(id);
        return Result.ok();
    }
}
