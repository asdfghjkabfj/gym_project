package com.apesource.course.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/** 课包明细：一个课包由哪些课程、各几次组成（对应外卖的 setmeal_dish） */
@Data
@TableName("setmeal_item")
public class SetmealItem implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long setmealId;
    private Long courseId;
    /** 课程名快照：课程以后改名，不影响已经卖出去的课包说明 */
    private String courseName;
    private Integer times;
    private Integer sort;
}
