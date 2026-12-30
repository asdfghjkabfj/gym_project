package com.apesource.member.vo;

import lombok.Data;

/**
 * 登录返回给前端的东西：token + 必要的会员信息。
 *
 * 为什么不直接返回 Member：
 *   1) 密码字段不能外泄，虽然会被置空，但返回类型本身就是"契约"，VO 更清楚；
 *   2) 前端登录后要拿 token 存起来，后续每个请求都带上，所以 token 必须一起返回。
 */
@Data
public class LoginVO {

    private String token;
    private Long id;
    private String phone;
    private String nickname;
    private String avatar;
    /** ADMIN=店长（能进 PC 后台），MEMBER=普通会员（只能进移动端） */
    private String role;

    public LoginVO(String token, Long id, String phone, String nickname, String avatar, String role) {
        this.token = token;
        this.id = id;
        this.phone = phone;
        this.nickname = nickname;
        this.avatar = avatar;
        this.role = role;
    }
}
