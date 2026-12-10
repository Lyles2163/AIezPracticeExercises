package org.leon.practicemodule.graph.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("kg_user_node_progress")
public class KgUserNodeProgress {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("user_id")
    private Long userId;
    @TableField("course_id")
    private Long courseId;
    @TableField("node_id")
    private Long nodeId;
    @TableField("status")
    private String status;
    @TableField("quiz_best_score")
    private Integer quizBestScore;
    @TableField("quiz_attempts")
    private Integer quizAttempts;
    @TableField("personal_note")
    private String personalNote;
    @TableField("mastered_at")
    private Date masteredAt;
    @TableField("updated_at")
    private Date updatedAt;
}
