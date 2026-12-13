package org.leon.practicemodule.share.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/** 题库与编程题统一共享审核状态实体（映射 qb_resource_share）。 */
@Data
@TableName("qb_resource_share")
public class QbResourceShare implements Serializable {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("resource_type")
    private String resourceType;

    @TableField("resource_id")
    private Long resourceId;

    @TableField("owner_id")
    private Long ownerId;

    @TableField("share_status")
    private String shareStatus;

    @TableField("submit_note")
    private String submitNote;

    @TableField("reviewer_id")
    private Long reviewerId;

    @TableField("review_note")
    private String reviewNote;

    @TableField("submitted_at")
    private Date submittedAt;

    @TableField("reviewed_at")
    private Date reviewedAt;

    @TableField("created_at")
    private Date createdAt;

    @TableField("updated_at")
    private Date updatedAt;
}
