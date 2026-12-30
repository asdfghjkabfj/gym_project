package com.apesource.shop.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.PageResult;
import com.apesource.shop.domain.Category;
import com.apesource.shop.domain.Product;
import com.apesource.shop.mapper.CategoryMapper;
import com.apesource.shop.mapper.ProductMapper;
import com.apesource.shop.service.ICategoryService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class CategoryServiceImpl extends ServiceImpl<CategoryMapper, Category> implements ICategoryService {

    /** 分类一改，商品列表缓存里的分类名也可能变，直接整体失效，简单可靠 */
    private static final String PRODUCT_CACHE_PREFIX = "gym:shop:products:*";

    private final ProductMapper productMapper;
    private final StringRedisTemplate redis;

    public CategoryServiceImpl(ProductMapper productMapper, StringRedisTemplate redis) {
        this.productMapper = productMapper;
        this.redis = redis;
    }

    @Override
    public List<Category> listEnabled(Integer type) {
        LambdaQueryWrapper<Category> qw = new LambdaQueryWrapper<Category>()
                .eq(Category::getStatus, 1)
                .orderByAsc(Category::getSort)
                .orderByAsc(Category::getId);
        if (type != null) {
            qw.eq(Category::getType, type);
        }
        return this.list(qw);
    }

    @Override
    public PageResult<Category> pageForAdmin(long page, long size, String keyword, Integer type) {
        LambdaQueryWrapper<Category> qw = new LambdaQueryWrapper<>();
        if (type != null) {
            qw.eq(Category::getType, type);
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.like(Category::getName, keyword);
        }
        qw.orderByAsc(Category::getSort).orderByAsc(Category::getId);
        Page<Category> p = this.page(new Page<>(page, size), qw);
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    @Override
    public Category saveCategory(Category form) {
        if (form.getName() == null || form.getName().isBlank()) {
            throw new BizException("分类名不能为空");
        }
        String name = form.getName().trim();
        Integer type = form.getType() == null ? 1 : form.getType();
        if (type < 1 || type > 2) {
            throw new BizException("分类类型只能是 1 商品 / 2 课程");
        }
        // 同类型下不允许重名：否则前台筛选会出现两个"健身餐"
        LambdaQueryWrapper<Category> dup = new LambdaQueryWrapper<Category>()
                .eq(Category::getName, name)
                .eq(Category::getType, type);
        if (form.getId() != null) {
            dup.ne(Category::getId, form.getId());
        }
        if (this.count(dup) > 0) {
            throw new BizException("分类「" + name + "」已存在");
        }

        Category c = new Category();
        c.setId(form.getId());
        c.setName(name);
        c.setType(type);
        c.setSort(form.getSort() == null ? 0 : form.getSort());
        c.setStatus(form.getStatus() == null ? 1 : form.getStatus());
        if (!this.saveOrUpdate(c)) {
            throw new BizException("分类保存失败");
        }
        evictProductCache();
        return c;
    }

    @Override
    public void changeStatus(Long id, Integer status) {
        Category c = new Category();
        c.setId(id);
        c.setStatus(status);
        if (!this.updateById(c)) {
            throw new BizException("分类不存在，id=" + id);
        }
        evictProductCache();
    }

    @Override
    public void removeCategory(Long id) {
        Category c = this.getById(id);
        if (c == null) {
            throw new BizException("分类不存在，id=" + id);
        }
        // 商品上的 category 存的就是分类 id，分类没了商品就成了孤儿数据
        long used = productMapper.selectCount(new LambdaQueryWrapper<Product>()
                .eq(Product::getCategory, id));
        if (used > 0) {
            throw new BizException("该分类下还有 " + used + " 个商品，先把商品改到别的分类或删除");
        }
        this.removeById(id);
        evictProductCache();
    }

    private void evictProductCache() {
        try {
            java.util.Set<String> keys = redis.keys(PRODUCT_CACHE_PREFIX);
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        } catch (Exception ignore) {
            // 缓存删不掉最多脏到 TTL
        }
    }
}
