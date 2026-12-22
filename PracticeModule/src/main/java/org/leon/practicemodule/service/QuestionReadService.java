package org.leon.practicemodule.service;

import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.pojo.vo.QuestionBatchItemVO;
import org.leon.practicemodule.pojo.vo.QuestionCurrentVO;
import org.leon.practicemodule.pojo.vo.QuestionItemVO;
import org.leon.practicemodule.pojo.vo.QuestionStudyVO;

/** 题库读侧（段 3）。 */
public interface QuestionReadService {

    PageVO<QuestionItemVO> page(Long userId, Long subjectId, Long pageNum, Long pageSize);

    /**
     * 按科目批量拉取完整脱敏题目（不含标准答案与解析），供前端本地 0ms 切题。
     * pageSize 默认 50、上限 100（PracticePages.MAX_SIZE）。
     */
    PageVO<QuestionBatchItemVO> batch(Long userId, Long subjectId, Long pageNum, Long pageSize);

    /** 背题/翻卡模式分页读题：返回包含标准答案与解析的学习卡片列表，不产生作答记录。 */
    PageVO<QuestionStudyVO> studyPage(Long userId, Long subjectId, Long pageNum, Long pageSize);

    /**
     * 取一道题。二选一：subjectId+mode（1顺序 3智能）走断点/优先题，questionId 取指定题。
     * 两个都给或都不给都是 40000——歧义参数不该由后端猜。
     */
    QuestionCurrentVO current(Long userId, Long subjectId, Integer mode, Long questionId);
}
