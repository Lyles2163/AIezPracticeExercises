package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_assignment_submission")
public class CmAssignmentSubmission {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("assignment_id")
    private Long assignmentId;
    @TableField("class_id")
    private Long classId;
    @TableField("user_id")
    private Long userId;
    @TableField("answers_json")
    private String answersJson;
    @TableField("total_questions")
    private Integer totalQuestions;
    @TableField("correct_count")
    private Integer correctCount;
    @TableField("earned_score")
    private Integer earnedScore;
    @TableField("max_score")
    private Integer maxScore;
    @TableField("duration_seconds")
    private Integer durationSeconds;
    @TableField("extra_duration_seconds")
    private Integer extraDurationSeconds;
    @TableField("submitted_at")
    private Date submittedAt;
}
