package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_assignment")
public class CmAssignment {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("class_id")
    private Long classId;
    @TableField("teacher_id")
    private Long teacherId;
    @TableField("title")
    private String title;
    @TableField("description")
    private String description;
    @TableField("subject_id")
    private Long subjectId;
    @TableField("subject_name")
    private String subjectName;
    @TableField("deadline_at")
    private Date deadlineAt;
    @TableField("status")
    private String status;
    @TableField("question_count")
    private Integer questionCount;
    @TableField("created_at")
    private Date createdAt;
    @TableField("updated_at")
    private Date updatedAt;
}
