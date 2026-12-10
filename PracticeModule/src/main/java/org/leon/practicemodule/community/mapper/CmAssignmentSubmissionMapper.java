package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmAssignmentSubmission;

import java.util.Collection;
import java.util.List;

@Mapper
public interface CmAssignmentSubmissionMapper extends BaseMapper<CmAssignmentSubmission> {

    record AssignmentCountRow(Long assignmentId, int cnt) {
    }

    @Select("SELECT * FROM cm_assignment_submission WHERE assignment_id = #{assignmentId} AND user_id = #{userId} LIMIT 1")
    CmAssignmentSubmission selectOne(@Param("assignmentId") Long assignmentId, @Param("userId") Long userId);

    @Select("SELECT * FROM cm_assignment_submission WHERE assignment_id = #{assignmentId} ORDER BY earned_score DESC, duration_seconds ASC, submitted_at ASC")
    List<CmAssignmentSubmission> selectByAssignment(@Param("assignmentId") Long assignmentId);

    @Select("<script>SELECT * FROM cm_assignment_submission WHERE user_id = #{userId} AND assignment_id IN "
            + "<foreach collection='assignmentIds' item='i' open='(' separator=',' close=')'>#{i}</foreach></script>")
    List<CmAssignmentSubmission> selectByUserAndAssignments(@Param("userId") Long userId,
                                                            @Param("assignmentIds") Collection<Long> assignmentIds);

    @Select("<script>SELECT assignment_id AS assignmentId, COUNT(*) AS cnt FROM cm_assignment_submission WHERE assignment_id IN "
            + "<foreach collection='assignmentIds' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY assignment_id</script>")
    List<AssignmentCountRow> countByAssignmentIds(@Param("assignmentIds") Collection<Long> assignmentIds);

    @Delete("DELETE FROM cm_assignment_submission WHERE assignment_id = #{assignmentId}")
    int deleteByAssignment(@Param("assignmentId") Long assignmentId);
}
