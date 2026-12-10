package org.leon.practicemodule.graph.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("kg_edge")
public class KgEdge {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("course_id")
    private Long courseId;
    @TableField("from_node_id")
    private Long fromNodeId;
    @TableField("to_node_id")
    private Long toNodeId;
    @TableField("relation_type")
    private String relationType;
    @TableField("label")
    private String label;
}
