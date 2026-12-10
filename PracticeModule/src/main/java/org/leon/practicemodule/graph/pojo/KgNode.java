package org.leon.practicemodule.graph.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("kg_node")
public class KgNode {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("course_id")
    private Long courseId;
    @TableField("chapter_no")
    private Integer chapterNo;
    @TableField("node_key")
    private String nodeKey;
    @TableField("title")
    private String title;
    @TableField("summary")
    private String summary;
    @TableField("formulas_json")
    private String formulasJson;
    @TableField("pitfalls_json")
    private String pitfallsJson;
    @TableField("quiz_json")
    private String quizJson;
    @TableField("difficulty")
    private Integer difficulty;
    @TableField("importance")
    private String importance;
    @TableField("node_type")
    private String nodeType;
    @TableField("sort_order")
    private Integer sortOrder;
    @TableField("creator_id")
    private Long creatorId;
    @TableField("created_at")
    private Date createdAt;
}
