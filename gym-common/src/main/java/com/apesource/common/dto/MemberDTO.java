package com.apesource.common.dto;

import lombok.Data;

import java.io.Serializable;

/** 会员的"对外简化版"：别的服务只需要认人和显示名字，不需要密码等敏感字段 */
@Data
public class MemberDTO implements Serializable {
    private Long id;
    private String phone;
    private String nickname;
    private Integer gender;
    private Integer status;
}
