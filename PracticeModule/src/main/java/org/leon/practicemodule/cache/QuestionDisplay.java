package org.leon.practicemodule.cache;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import org.leon.practicemodule.pojo.vo.QuestionVO;

/**
 * 取题快照的缓存值。刻意只装脱敏后的 QuestionVO 与状态位，
 * 不装 QbQuestion 实体、answer_json、analysis 或 is_correct —— Redis 里没有答案真值，
 * 与 spec 5.5「后端永不读真值」保持同一口径。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class QuestionDisplay {

    /** 题目不存在（空值哨兵，防穿透） */
    private boolean missing;
    /** 1启用 0下架：下架要立即拒绝，不能等 TTL */
    private Integer status;
    private QuestionVO vo;
}
