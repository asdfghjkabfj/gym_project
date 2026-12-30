package com.apesource.common;

/**
 * 业务异常：用来主动"打断"流程。
 *
 * 典型用法是分布式事务那段——比如卡里次数不够、名额已满，
 * 直接 throw new BizException("名额已满")，让整个全局事务回滚。
 * 和系统异常（空指针之类）区分开，方便统一转换成 Result 返回给前端。
 */
public class BizException extends RuntimeException {

    private final Integer code;

    public BizException(String message) {
        super(message);
        this.code = 500;
    }

    public BizException(Integer code, String message) {
        super(message);
        this.code = code;
    }

    public Integer getCode() {
        return code;
    }
}
