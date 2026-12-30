package com.apesource.order.feign;

import com.apesource.common.Result;
import com.apesource.common.dto.ProductDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 商品服务客户端：查商品 + 扣库存 */
@FeignClient("service-shop")
public interface ShopClient {

    @GetMapping("/product/{id}")
    Result<ProductDTO> getProduct(@PathVariable("id") Long id);

    @PostMapping("/product/deduct")
    Result<Void> deduct(@RequestParam("productId") Long productId, @RequestParam("num") int num);

    @PostMapping("/product/refund")
    Result<Void> refund(@RequestParam("productId") Long productId, @RequestParam("num") int num);
}
