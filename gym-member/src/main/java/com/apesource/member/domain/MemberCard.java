package com.apesource.member.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 会员卡。remainCount（剩余次数）是后面"约课扣次数"要扣的字段，
 * 也是分布式事务里的关键数据——它和排课名额不在同一个服务。
 */
@Data
@TableName("member_card")
public class MemberCard implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long memberId;
    private String cardName;
    private Integer totalCount;
    /** 剩余次数 */
    private Integer remainCount;
    private BigDecimal balance;
    private LocalDate expireDate;
    /** 0失效 1有效 */
    private Integer status;
    private LocalDateTime createTime;
}
