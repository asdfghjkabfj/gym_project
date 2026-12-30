package com.apesource.shop.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.PageResult;
import com.apesource.shop.domain.Product;
import com.apesource.shop.mapper.ProductMapper;
import com.apesource.shop.service.IProductService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Set;

@Service
public class ProductServiceImpl extends ServiceImpl<ProductMapper, Product> implements IProductService {

    /**
     * 商品列表是典型的"读多写少"：首页、商城页都要读，改动只有店长上下架/改库存。
     * 用「Cache Aside」模式：读先查缓存，没有就回源并写回；写操作直接删缓存，下次读自然重建。
     */
    private static final String CACHE_PREFIX = "gym:shop:products:";
    private static final Duration TTL = Duration.ofMinutes(5);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final com.apesource.shop.mapper.CategoryMapper categoryMapper;

    public ProductServiceImpl(StringRedisTemplate redis, ObjectMapper json,
                              com.apesource.shop.mapper.CategoryMapper categoryMapper) {
        this.redis = redis;
        this.json = json;
        this.categoryMapper = categoryMapper;
    }

    @Override
    public List<Product> listOnSale(Integer category) {
        String key = CACHE_PREFIX + (category == null ? "all" : category);
        // 1) 读缓存。Redis 出任何问题都降级为查库，不能让缓存故障拖垮接口
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                return json.readValue(cached, new TypeReference<List<Product>>() {
                });
            }
        } catch (Exception ignore) {
            // 缓存坏了就当作没命中
        }

        // 2) 回源查库
        LambdaQueryWrapper<Product> qw = new LambdaQueryWrapper<Product>()
                .eq(Product::getStatus, 1)
                .orderByAsc(Product::getId);
        if (category != null) {
            qw.eq(Product::getCategory, category);
        }
        List<Product> list = this.list(qw);

        // 3) 写回缓存
        try {
            redis.opsForValue().set(key, json.writeValueAsString(list), TTL);
        } catch (Exception ignore) {
            // 写失败不影响返回
        }
        return list;
    }

    @Override
    public PageResult<Product> pageForAdmin(long page, long size, Integer category, String keyword) {
        LambdaQueryWrapper<Product> qw = new LambdaQueryWrapper<>();
        if (category != null) {
            qw.eq(Product::getCategory, category);
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(Product::getName, keyword).or().like(Product::getDescription, keyword));
        }
        qw.orderByAsc(Product::getId);
        Page<Product> p = this.page(new Page<>(page, size), qw);
        // 后台列表不走缓存，要看到实时库存
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    /**
     * 扣库存：判断与扣减放在同一条 SQL 里，避免并发下超卖。
     * update product set stock = stock - num where id = ? and stock >= num
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deductStock(Long productId, int num) {
        if (num <= 0) {
            throw new BizException("购买数量必须大于 0");
        }
        int rows = this.baseMapper.update(null, new LambdaUpdateWrapper<Product>()
                .setSql("stock = stock - " + num)
                .eq(Product::getId, productId)
                .eq(Product::getStatus, 1)
                .ge(Product::getStock, num));
        if (rows == 0) {
            throw new BizException("库存不足，商品id=" + productId);
        }
        evictAll();
        System.out.println(">>> [商品] productId=" + productId + " 扣库存 " + num);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refundStock(Long productId, int num) {
        this.baseMapper.update(null, new LambdaUpdateWrapper<Product>()
                .setSql("stock = stock + " + num)
                .eq(Product::getId, productId));
        evictAll();
        System.out.println(">>> [商品] productId=" + productId + " 回补库存 " + num);
    }

    @Override
    public void updateStock(Long productId, Integer stock) {
        Product p = new Product();
        p.setId(productId);
        p.setStock(stock);
        if (!this.updateById(p)) {
            throw new BizException("商品不存在，id=" + productId);
        }
        evictAll();
    }

    /**
     * 编辑商品资料：只允许改名称/分类/价格/描述。
     * 库存和上下架故意不在这里改——库存有单独的"改库存"接口、上下架有单独接口，
     * 混在一起容易被一个陈旧的表单把库存覆盖回去（并发丢更新）。
     */
    @Override
    public void updateInfo(Long productId, Product form) {
        Product old = this.getById(productId);
        if (old == null) {
            throw new BizException("商品不存在，id=" + productId);
        }
        if (form.getName() == null || form.getName().isBlank()) {
            throw new BizException("商品名不能为空");
        }
        if (form.getPrice() == null || form.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("价格必须大于 0");
        }
        if (form.getCategory() != null && categoryMapper.selectById(form.getCategory()) == null) {
            throw new BizException("分类不存在，id=" + form.getCategory());
        }

        Product p = new Product();
        p.setId(productId);
        p.setName(form.getName().trim());
        p.setCategory(form.getCategory() == null ? old.getCategory() : form.getCategory());
        p.setPrice(form.getPrice());
        // 描述允许清空，所以不能用 isBlank 判断，直接置空也要写下去
        p.setDescription(form.getDescription() == null ? "" : form.getDescription());
        if (!this.updateById(p)) {
            throw new BizException("商品不存在，id=" + productId);
        }
        evictAll();
        System.out.println(">>> [商品] productId=" + productId + " 资料已更新");
    }

    @Override
    public void changeStatus(Long productId, Integer status) {
        Product p = new Product();
        p.setId(productId);
        p.setStatus(status);
        if (!this.updateById(p)) {
            throw new BizException("商品不存在，id=" + productId);
        }
        evictAll();
    }

    @Override
    public void removeProduct(Long productId) {
        Product p = this.getById(productId);
        if (p == null) {
            throw new BizException("商品不存在或已删除，id=" + productId);
        }
        // removeById 在有 @TableLogic 时只把 deleted 置 1，不会被物理删除
        this.removeById(productId);
        evictAll();
        System.out.println(">>> [商品] productId=" + productId + " 已逻辑删除");
    }

    /**
     * 商品一改，所有分类的缓存都得失效（因为"全部"和"健身餐"这些 key 里都含这件商品）。
     * 用 keys 模糊删除：数据量小没问题；数据量大要用 SCAN 或按分类维护 key 集合。
     */
    private void evictAll() {
        try {
            Set<String> keys = redis.keys(CACHE_PREFIX + "*");
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        } catch (Exception ignore) {
            // 删缓存失败不影响主流程，最多脏到 TTL 过期
        }
    }
}
