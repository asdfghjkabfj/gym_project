package com.apesource.common.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 会员卡 —— 订单服务通过 Feign 调会员服务时拿到的对象。
 * 约课时要先看这张卡还有没有次数、有没有过期，挑一张能用的，
 * 然后把卡的 id 记到预约记录里，退课时按这张卡退，才退得准。
 */
@Data
public class MemberCardDTO implements Serializable {

    private Long id;
    private Long memberId;
    /** 卡名，如"10次私教卡" */
    private String cardName;
    /** 总次数 */
    private Integer totalCount;
    /** 剩余次数 */
    private Integer remainCount;
    private BigDecimal balance;
    /** 到期日，null 表示长期有效 */
    private LocalDate expireDate;
    /** 0 失效 1 有效 */
    private Integer status;
}
