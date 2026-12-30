package com.apesource.member.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 会员。表名 member 和类名一致，@TableName 写上更稳（避免类名大小写映射踩坑）。
 */
@Data
@TableName("member")
public class Member implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 手机号，登录账号 */
    private String phone;
    private String password;
    private String nickname;
    private String avatar;
    /** 0未知 1男 2女 */
    private Integer gender;
    /** 角色：ADMIN=店长（能进 PC 后台），MEMBER=普通会员 */
    private String role;
    /**
     * 钱包余额：一个会员只有一个余额，办卡、约课（没次卡时按单节价）、买商品都从这里扣。
     * 卡上不再放钱——卡只记"能做多少次/多少天"，钱统一放钱包，账才对得上。
     */
    private java.math.BigDecimal balance;
    /** 0禁用 1正常 */
    private Integer status;
    private LocalDateTime createTime;
}
