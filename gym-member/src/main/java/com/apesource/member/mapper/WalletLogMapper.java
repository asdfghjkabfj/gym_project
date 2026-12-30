package com.apesource.member.mapper;

import com.apesource.member.domain.WalletLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;

/**
 * 钱包流水 Mapper。
 * 除了基础的增删改查，这里用两个聚合 SQL 给后台数据概览算营收——
 * 用 SQL 的 sum 直接把账算在数据库里，不用把几万条流水捞到 Java 里再循环。
 */
@Mapper
public interface WalletLogMapper extends BaseMapper<WalletLog> {

    /**
     * 消费总额：买卡(2) + 商城(3) + 约课(4) 三类支出，取绝对值求和。
     * amount 存的是带符号的数（支出为负），所以用 ABS。
     * since 传 null 表示全部时间，传时间点表示只看这之后（算今日营收用）。
     */
    @Select("<script>"
            + "SELECT COALESCE(SUM(ABS(amount)), 0) FROM wallet_log "
            + "WHERE biz_type IN (2, 3, 4) "
            + "<if test='since != null'> AND create_time &gt;= #{since} </if>"
            + "</script>")
    BigDecimal sumConsume(@Param("since") java.time.LocalDateTime since);

    /** 退款总额：商品退款(5) + 预约退款(6)，这些钱退回了会员钱包，要从营收里扣掉 */
    @Select("SELECT COALESCE(SUM(ABS(amount)), 0) FROM wallet_log WHERE biz_type IN (5, 6)")
    BigDecimal sumRefund();

    /** 会员钱包余额总量：还没消费掉的预收款，店长要盯这个数（等于平台的负债） */
    @Select("SELECT COALESCE(SUM(balance), 0) FROM member WHERE status = 1")
    BigDecimal sumMemberBalance();
}