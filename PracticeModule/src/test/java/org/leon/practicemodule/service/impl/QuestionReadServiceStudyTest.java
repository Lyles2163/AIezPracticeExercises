package org.leon.practicemodule.service.impl;

import org.junit.jupiter.api.Test;
import org.leon.practicemodule.mapper.LatestAnswerRow;
import org.leon.practicemodule.mapper.QbQuestionMapper;
import org.leon.practicemodule.mapper.QbQuestionOptionMapper;
import org.leon.practicemodule.mapper.QbSubjectMapper;
import org.leon.practicemodule.mapper.QbUserAnswerRecordMapper;
import org.leon.practicemodule.mapper.QbUserFavoriteMapper;
import org.leon.practicemodule.mapper.QbUserWrongMapper;
import org.leon.practicemodule.pojo.QbQuestion;
import org.leon.practicemodule.pojo.QbQuestionOption;
import org.leon.practicemodule.pojo.QbSubject;
import org.leon.practicemodule.pojo.vo.PageVO;
import org.leon.practicemodule.pojo.vo.QuestionStudyVO;
import org.leon.practicemodule.service.PracticeMasker;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuestionReadServiceStudyTest {

    @Test
    void studyPageReturnsAnswerAnalysisOptionsAndUserState() {
        QbQuestionMapper questionMapper = mock(QbQuestionMapper.class);
        QbUserAnswerRecordMapper recordMapper = mock(QbUserAnswerRecordMapper.class);
        QbUserFavoriteMapper favoriteMapper = mock(QbUserFavoriteMapper.class);
        QbSubjectMapper subjectMapper = mock(QbSubjectMapper.class);
        QbUserWrongMapper wrongMapper = mock(QbUserWrongMapper.class);
        QbQuestionOptionMapper optionMapper = mock(QbQuestionOptionMapper.class);

        QbSubject subject = new QbSubject();
        subject.setId(10L);
        subject.setOwnerId(1L);
        subject.setStatus(1);
        when(subjectMapper.selectById(10L)).thenReturn(subject);

        QbQuestion q = new QbQuestion();
        q.setId(101L);
        q.setSubjectId(10L);
        q.setType(1);
        q.setTitle("HTTP 默认端口是？");
        q.setAnswerJson("\"A\"");
        q.setAnalysis("HTTP 明文默认端口为 80。");
        q.setDifficulty(1);
        q.setTagsJson("[\"HTTP\",\"端口\"]");
        when(questionMapper.countEnabledBySubject(10L)).thenReturn(1L);
        when(questionMapper.selectEnabledStudyPage(10L, 0L, 20L)).thenReturn(List.of(q));

        QbQuestionOption optA = new QbQuestionOption();
        optA.setQuestionId(101L);
        optA.setOptionKey("A");
        optA.setContent("80");
        QbQuestionOption optB = new QbQuestionOption();
        optB.setQuestionId(101L);
        optB.setOptionKey("B");
        optB.setContent("443");
        when(optionMapper.selectDisplayOptionsByQuestions(List.of(101L))).thenReturn(List.of(optA, optB));

        when(recordMapper.selectLatestByQuestions(eq(99L), anyCollection()))
                .thenReturn(List.of(new LatestAnswerRow(500L, 101L, "\"A\"", 1, 1)));
        when(favoriteMapper.selectFavoritedQuestionIds(eq(99L), anyCollection()))
                .thenReturn(List.of(101L));

        QuestionReadServiceImpl service = new QuestionReadServiceImpl(
                questionMapper, recordMapper, favoriteMapper, subjectMapper,
                wrongMapper, optionMapper, new PracticeMasker());

        PageVO<QuestionStudyVO> page = service.studyPage(99L, 10L, 1L, 20L);
        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getList().size());

        QuestionStudyVO item = page.getList().get(0);
        assertEquals(1, item.getIndex());
        assertEquals("单选题", item.getTypeName());
        assertEquals("\"A\"", item.getAnswerJson());
        assertEquals("HTTP 明文默认端口为 80。", item.getAnalysis());
        assertEquals(2, item.getOptions().size());
        assertEquals(1, item.getAnswerStatus());
        assertTrue(item.isFavorited());
        assertEquals(List.of("HTTP", "端口"), item.getTags());
    }
}
