package org.leon.practicemodule.share.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/** 题库与编程题共享审核流转日志实体（映射 qb_share_review_log）。 */
@Data
@TableName("qb_share_review_log")
public class QbShareReviewLog implements Serializable {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("resource_type")
    private String resourceType;

    @TableField("resource_id")
    private Long resourceId;

    @TableField("operator_id")
    private Long operatorId;

    @TableField("action")
    private String action;

    @TableField("from_status")
    private String fromStatus;

    @TableField("to_status")
    private String toStatus;

    @TableField("note")
    private String note;

    @TableField("created_at")
    private Date createdAt;
}
