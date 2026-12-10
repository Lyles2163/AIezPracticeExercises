package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_wall_note_like")
public class CmWallNoteLike {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("note_id")
    private Long noteId;
    @TableField("user_id")
    private Long userId;
    @TableField("created_at")
    private Date createdAt;
}
