package org.leon.practicemodule.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.oj.pojo.OjTestcase;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OjTestcaseMapper extends BaseMapper<OjTestcase> {

    record TestcaseCountRow(Long problemId, long totalCount, long sampleCount) {
    }

    /** 判题用：判题器要的是全部用例（含隐藏），走 uk_problem_seq */
    @Select("SELECT * FROM oj_testcase WHERE problem_id = #{problemId} ORDER BY seq")
    List<OjTestcase> selectByProblemId(@Param("problemId") Long problemId);

    /** 展示用：只取示例用例，隐藏用例绝不出接口 */
    @Select("SELECT * FROM oj_testcase WHERE problem_id = #{problemId} AND is_sample = 1 ORDER BY seq")
    List<OjTestcase> selectSamples(@Param("problemId") Long problemId);

    /** 批量统计多道编程题的总用例数与示例用例数（零 N+1）。调用方需保证 problemIds 非空。 */
    @Select("<script>SELECT problem_id AS problemId, COUNT(*) AS totalCount, "
            + "SUM(CASE WHEN is_sample = 1 THEN 1 ELSE 0 END) AS sampleCount "
            + "FROM oj_testcase WHERE problem_id IN "
            + "<foreach collection='problemIds' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY problem_id</script>")
    List<TestcaseCountRow> countByProblemIds(@Param("problemIds") Collection<Long> problemIds);

    @Delete("DELETE FROM oj_testcase WHERE problem_id = #{problemId}")
    int deleteByProblemId(@Param("problemId") Long problemId);
}
