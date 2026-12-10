package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_wall_note_report")
public class CmWallNoteReport {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("note_id")
    private Long noteId;
    @TableField("reporter_id")
    private Long reporterId;
    @TableField("reason")
    private String reason;
    @TableField("created_at")
    private Date createdAt;
}
