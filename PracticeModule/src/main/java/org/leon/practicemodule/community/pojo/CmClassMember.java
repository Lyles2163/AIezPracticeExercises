package org.leon.practicemodule.community.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

@Data
@TableName("cm_class_member")
public class CmClassMember {
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    @TableField("class_id")
    private Long classId;
    @TableField("user_id")
    private Long userId;
    @TableField("role")
    private String role;
    @TableField("joined_at")
    private Date joinedAt;
}
