package org.leon.practicemodule.graph.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("kg_course")
public class KgCourse {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("course_key")
    private String courseKey;
    @TableField("title")
    private String title;
    @TableField("subtitle")
    private String subtitle;
    @TableField("accent_color")
    private String accentColor;
    @TableField("subject_hint")
    private String subjectHint;
    @TableField("sort_order")
    private Integer sortOrder;
    @TableField("created_at")
    private Date createdAt;
}
