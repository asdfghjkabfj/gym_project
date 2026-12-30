package com.apesource.training.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 动作库：杠铃卧推、哑铃上斜卧推 … 训练日明细通过 action_id 引用
 */
@Data
@TableName("training_action")
public class TrainingAction implements Serializable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    /** 部位：胸/背/腿/肩/手臂/核心 */
    private String part;
    /** 器械：杠铃/哑铃/器械/绳索/自重 */
    private String equipment;
    /** 动作要点 */
    private String intro;
}