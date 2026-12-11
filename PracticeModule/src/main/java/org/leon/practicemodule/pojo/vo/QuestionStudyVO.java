package org.leon.practicemodule.pojo.vo;

import lombok.Data;

import java.util.List;

/**
 * 背题/翻卡模式专用的完整学习题目视图。
 * 与答题态的 {@link QuestionVO} 物理隔离：不影响答题态防泄密白名单（spec 5.4），
 * 仅在用户主动切换至背题模式调用 {@code GET /practice/question/study} 时返回标准答案与解析。
 */
@Data
public class QuestionStudyVO {

    private Integer index;
    private Long questionId;
    private Long subjectId;
    private Integer type;
    private String typeName;
    private String title;
    private List<QuestionVO.OptionVO> options;
    private String answerJson;
    private String analysis;
    private Integer difficulty;
    private List<String> tags;
    /** 0未作答 1最近答对 2最近答错 3待自评 */
    private Integer answerStatus;
    private boolean favorited;
}
