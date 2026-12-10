package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmAssignmentQuestion;

import java.util.List;

@Mapper
public interface CmAssignmentQuestionMapper extends BaseMapper<CmAssignmentQuestion> {

    @Select("SELECT * FROM cm_assignment_question WHERE assignment_id = #{assignmentId} ORDER BY sort_order ASC, id ASC")
    List<CmAssignmentQuestion> selectByAssignment(@Param("assignmentId") Long assignmentId);

    @Delete("DELETE FROM cm_assignment_question WHERE assignment_id = #{assignmentId}")
    int deleteByAssignment(@Param("assignmentId") Long assignmentId);
}
