package org.leon.practicemodule.cache;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import org.leon.practicemodule.pojo.QbSubject;

/**
 * 科目可见性判定的缓存值。是全局视图（不带 userId）：
 * 公共 / 本人 / 已过审共享三种判定都只需要这几个字段，userId 在调用方参与比较。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SubjectVisibility {

    private boolean missing;
    private Integer status;
    private Long ownerId;
    private String subjectKey;
    private boolean shareApproved;

    /** 还原成最小 QbSubject，只为复用 SubjectGuards.isPublicSubject 的既有判定，避免规则分叉 */
    public QbSubject toSubject() {
        QbSubject s = new QbSubject();
        s.setOwnerId(ownerId);
        s.setSubjectKey(subjectKey);
        s.setStatus(status);
        return s;
    }
}
