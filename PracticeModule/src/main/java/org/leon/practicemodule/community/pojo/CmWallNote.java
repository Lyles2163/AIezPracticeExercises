package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

@Data
@TableName("cm_wall_note")
public class CmWallNote {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("author_id")
    private Long authorId;
    @TableField("author_alias")
    private String authorAlias;
    @TableField("content")
    private String content;
    @TableField("color")
    private String color;
    @TableField("pos_x")
    private Integer posX;
    @TableField("pos_y")
    private Integer posY;
    @TableField("rotation")
    private BigDecimal rotation;
    @TableField("card_style")
    private String cardStyle;
    @TableField("featured")
    private Integer featured;
    @TableField("anonymous")
    private Integer anonymous;
    @TableField("like_count")
    private Integer likeCount;
    @TableField("reply_count")
    private Integer replyCount;
    @TableField("report_count")
    private Integer reportCount;
    @TableField("status")
    private Integer status;
    @TableField("created_at")
    private Date createdAt;
    @TableField("updated_at")
    private Date updatedAt;
}
