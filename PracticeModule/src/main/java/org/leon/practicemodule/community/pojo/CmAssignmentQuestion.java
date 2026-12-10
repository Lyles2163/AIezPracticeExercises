package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("cm_assignment_question")
public class CmAssignmentQuestion {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("assignment_id")
    private Long assignmentId;
    @TableField("source_question_id")
    private Long sourceQuestionId;
    @TableField("type")
    private Integer type;
    @TableField("title")
    private String title;
    @TableField("options_json")
    private String optionsJson;
    @TableField("answer_json")
    private String answerJson;
    @TableField("analysis")
    private String analysis;
    @TableField("difficulty")
    private Integer difficulty;
    @TableField("score")
    private Integer score;
    @TableField("sort_order")
    private Integer sortOrder;
}
