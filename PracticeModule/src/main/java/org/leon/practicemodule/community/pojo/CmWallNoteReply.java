package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_wall_note_reply")
public class CmWallNoteReply {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("note_id")
    private Long noteId;
    @TableField("author_id")
    private Long authorId;
    @TableField("reply_to_reply_id")
    private Long replyToReplyId;
    @TableField("reply_to_user_id")
    private Long replyToUserId;
    @TableField("content")
    private String content;
    @TableField("created_at")
    private Date createdAt;
}
