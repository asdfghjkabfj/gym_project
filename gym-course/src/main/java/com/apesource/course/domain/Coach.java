package com.apesource.course.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("coach")
public class Coach implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String phone;
    /** 专长：减脂/增肌/康复 */
    private String specialty;
    private String intro;
    /** 0离职 1在职 */
    private Integer status;
    private LocalDateTime createTime;
}
