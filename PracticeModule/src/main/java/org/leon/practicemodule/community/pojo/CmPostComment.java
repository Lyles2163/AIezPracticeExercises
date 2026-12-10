package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_post_comment")
public class CmPostComment {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("post_id")
    private Long postId;
    @TableField("author_id")
    private Long authorId;
    @TableField("reply_to_comment_id")
    private Long replyToCommentId;
    @TableField("reply_to_user_id")
    private Long replyToUserId;
    @TableField("content")
    private String content;
    @TableField("created_at")
    private Date createdAt;
}
