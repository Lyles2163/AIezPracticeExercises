package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_study_session")
public class CmStudySession {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("user_id")
    private Long userId;
    @TableField("class_id")
    private Long classId;
    @TableField("duration_seconds")
    private Integer durationSeconds;
    @TableField("topic")
    private String topic;
    @TableField("created_at")
    private Date createdAt;
}
