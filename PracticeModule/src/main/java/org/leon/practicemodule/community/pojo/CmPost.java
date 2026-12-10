package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_post")
public class CmPost {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("author_id")
    private Long authorId;
    @TableField("class_id")
    private Long classId;
    @TableField("visibility")
    private String visibility;
    @TableField("content")
    private String content;
    @TableField("images_json")
    private String imagesJson;
    @TableField("tags_json")
    private String tagsJson;
    @TableField("like_count")
    private Integer likeCount;
    @TableField("comment_count")
    private Integer commentCount;
    @TableField("created_at")
    private Date createdAt;
    @TableField("updated_at")
    private Date updatedAt;
}
