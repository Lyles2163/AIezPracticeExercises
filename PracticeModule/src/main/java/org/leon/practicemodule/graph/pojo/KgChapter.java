package org.leon.practicemodule.graph.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("kg_chapter")
public class KgChapter {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("course_id")
    private Long courseId;
    @TableField("chapter_no")
    private Integer chapterNo;
    @TableField("title")
    private String title;
    @TableField("description")
    private String description;
}
