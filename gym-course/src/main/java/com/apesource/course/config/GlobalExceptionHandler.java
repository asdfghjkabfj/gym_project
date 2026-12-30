package com.apesource.course.config;

import com.apesource.common.BizException;
import com.apesource.common.Result;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理：把 BizException 转成统一的 Result，前端才能拿到 code/message。
 * 不写这个，业务异常会变成 Spring 默认的 500 错误页（一串 timestamp/path 的 JSON）。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public Result<Void> handleBiz(BizException e) {
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> handleOther(Exception e) {
        e.printStackTrace();
        return Result.fail("服务器异常：" + e.getMessage());
    }
}
