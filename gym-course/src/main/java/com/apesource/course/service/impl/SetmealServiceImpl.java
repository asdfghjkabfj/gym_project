package com.apesource.course.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.PageResult;
import com.apesource.common.dto.SetmealDTO;
import com.apesource.course.domain.Setmeal;
import com.apesource.course.domain.SetmealItem;
import com.apesource.course.mapper.SetmealItemMapper;
import com.apesource.course.mapper.SetmealMapper;
import com.apesource.course.service.ISetmealService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class SetmealServiceImpl extends ServiceImpl<SetmealMapper, Setmeal> implements ISetmealService {

    private final SetmealItemMapper itemMapper;

    public SetmealServiceImpl(SetmealItemMapper itemMapper) {
        this.itemMapper = itemMapper;
    }

    @Override
    public List<Setmeal> listOnSale() {
        return this.list(new LambdaQueryWrapper<Setmeal>()
                .eq(Setmeal::getStatus, 1)
                .orderByAsc(Setmeal::getId));
    }

    @Override
    public PageResult<Setmeal> pageForAdmin(long page, long size, String keyword) {
        LambdaQueryWrapper<Setmeal> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(Setmeal::getName, keyword);
        }
        qw.orderByAsc(Setmeal::getId);
        Page<Setmeal> p = this.page(new Page<>(page, size), qw);
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    @Override
    public Setmeal saveSetmeal(Setmeal form) {
        if (form.getName() == null || form.getName().isBlank()) {
            throw new BizException("课包名不能为空");
        }
        if (form.getPrice() == null || form.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException("价格必须大于 0");
        }
        // 卡类型：1 次数卡必须有次数；2 时长卡（月卡/季卡/年卡）不限次，次数固定 0
        Integer type = form.getType() == null ? 1 : form.getType();
        if (type != 1 && type != 2) {
            throw new BizException("卡类型只能是 1（次数卡）或 2（时长卡）");
        }
        Integer totalTimes = form.getTotalTimes();
        if (type == 2) {
            totalTimes = 0;
        } else if (totalTimes == null || totalTimes <= 0) {
            throw new BizException("次数卡的总次数必须大于 0");
        }
        if (form.getValidDays() == null || form.getValidDays() <= 0) {
            throw new BizException("有效天数必须大于 0");
        }
        Setmeal s = new Setmeal();
        s.setId(form.getId());
        s.setName(form.getName().trim());
        s.setPrice(form.getPrice());
        s.setType(type);
        s.setTotalTimes(totalTimes);
        s.setValidDays(form.getValidDays());
        s.setDescription(form.getDescription() == null ? "" : form.getDescription());
        s.setStatus(form.getStatus() == null ? 1 : form.getStatus());
        if (!this.saveOrUpdate(s)) {
            throw new BizException("卡项保存失败");
        }
        return s;
    }

    @Override
    public void changeStatus(Long id, Integer status) {
        Setmeal s = new Setmeal();
        s.setId(id);
        s.setStatus(status);
        if (!this.updateById(s)) {
            throw new BizException("课包不存在，id=" + id);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeSetmeal(Long id) {
        Setmeal s = this.getById(id);
        if (s == null) {
            throw new BizException("课包不存在或已删除，id=" + id);
        }
        this.removeById(id);
        itemMapper.delete(new LambdaQueryWrapper<SetmealItem>().eq(SetmealItem::getSetmealId, id));
    }

    @Override
    public List<SetmealItem> itemsOf(Long setmealId) {
        return itemMapper.selectList(new LambdaQueryWrapper<SetmealItem>()
                .eq(SetmealItem::getSetmealId, setmealId)
                .orderByAsc(SetmealItem::getSort));
    }

    @Override
    public SetmealDTO toDTO(Long id) {
        Setmeal s = this.getById(id);
        if (s == null) {
            throw new BizException("课包不存在或已删除，id=" + id);
        }
        SetmealDTO d = new SetmealDTO();
        d.setId(s.getId());
        d.setName(s.getName());
        d.setPrice(s.getPrice());
        d.setType(s.getType());
        d.setTotalTimes(s.getTotalTimes());
        d.setValidDays(s.getValidDays());
        d.setDescription(s.getDescription());
        d.setStatus(s.getStatus());
        d.setCreateTime(s.getCreateTime());
        return d;
    }
}
