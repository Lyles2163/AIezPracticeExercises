package org.leon.practicemodule.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.oj.pojo.OjProblem;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OjProblemMapper extends BaseMapper<OjProblem> {

    record ProblemListRow(Long id,
                          String title,
                          Integer difficulty,
                          Integer timeLimitMs,
                          Integer memoryLimitMb,
                          Long submitCount,
                          Long acceptedCount,
                          Double acceptRate) {
    }

    record ProblemSubmitAggRow(Long problemId, long submitCount, long acceptedCount) {
    }

    /**
     * 题目列表（支持公共内置题 + 过审共享题 + 当前用户本人创建的私有/待审题）。
     * scope:
     *   - "public": 仅系统内置公共题与已过审共享题
     *   - "mine":   仅当前用户创建的个人编程题
     *   - 其他/空:  公共题 + 过审共享题 + 当前用户创建的个人编程题
     */
    @Select("<script>SELECT p.id, p.title, p.difficulty, "
            + "p.time_limit_ms AS timeLimitMs, p.memory_limit_mb AS memoryLimitMb, "
            + "COALESCE(s.total_count, 0) AS submitCount, "
            + "COALESCE(s.ac_count, 0) AS acceptedCount, "
            + "COALESCE(s.accept_rate, 0) AS acceptRate "
            + "FROM oj_problem p "
            + "LEFT JOIN qb_resource_share rs "
            + "  ON rs.resource_type = 'OJ_PROBLEM' AND rs.resource_id = p.id "
            + "LEFT JOIN (SELECT problem_id, "
            + "                  COUNT(*) AS total_count, "
            + "                  SUM(CASE WHEN status = 'AC' THEN 1 ELSE 0 END) AS ac_count, "
            + "                  ROUND(SUM(CASE WHEN status = 'AC' THEN 1 ELSE 0 END) * 1.0 / COUNT(*), 2) "
            + "                      AS accept_rate "
            + "           FROM oj_submission GROUP BY problem_id) s "
            + "  ON s.problem_id = p.id "
            + "WHERE p.status = 1 "
            + "<choose>"
            + "  <when test='scope == \"public\"'>"
            + "    AND (rs.id IS NULL OR rs.share_status = 'APPROVED')"
            + "  </when>"
            + "  <when test='scope == \"mine\"'>"
            + "    AND rs.owner_id = #{userId}"
            + "  </when>"
            + "  <otherwise>"
            + "    AND (rs.id IS NULL OR rs.share_status = 'APPROVED' "
            + "         <if test='userId != null'> OR rs.owner_id = #{userId} </if>)"
            + "  </otherwise>"
            + "</choose> "
            + "ORDER BY CASE WHEN rs.id IS NULL THEN 0 WHEN rs.share_status = 'APPROVED' THEN 1 ELSE 2 END ASC, "
            + "p.id DESC LIMIT #{offset}, #{pageSize}</script>")
    List<ProblemListRow> selectVisibleEnabledPage(@Param("userId") Long userId,
                                                  @Param("scope") String scope,
                                                  @Param("offset") long offset,
                                                  @Param("pageSize") long pageSize);

    /** 保留旧方法兼容单测与历史调用 */
    @Select("SELECT p.id, p.title, p.difficulty, "
            + "p.time_limit_ms AS timeLimitMs, p.memory_limit_mb AS memoryLimitMb, "
            + "COALESCE(s.total_count, 0) AS submitCount, "
            + "COALESCE(s.ac_count, 0) AS acceptedCount, "
            + "COALESCE(s.accept_rate, 0) AS acceptRate "
            + "FROM oj_problem p "
            + "LEFT JOIN (SELECT problem_id, "
            + "                  COUNT(*) AS total_count, "
            + "                  SUM(CASE WHEN status = 'AC' THEN 1 ELSE 0 END) AS ac_count, "
            + "                  ROUND(SUM(CASE WHEN status = 'AC' THEN 1 ELSE 0 END) * 1.0 / COUNT(*), 2) "
            + "                      AS accept_rate "
            + "           FROM oj_submission GROUP BY problem_id) s "
            + "  ON s.problem_id = p.id "
            + "WHERE p.status = 1 ORDER BY p.id LIMIT #{offset}, #{pageSize}")
    List<ProblemListRow> selectEnabledPage(@Param("offset") long offset,
                                           @Param("pageSize") long pageSize);

    /** 个人编程题管理页：计数 */
    @Select("<script>SELECT COUNT(*) FROM oj_problem p "
            + "INNER JOIN qb_resource_share rs "
            + "  ON rs.resource_type = 'OJ_PROBLEM' AND rs.resource_id = p.id "
            + "WHERE rs.owner_id = #{ownerId} "
            + "<if test='difficulty != null'> AND p.difficulty = #{difficulty} </if>"
            + "<if test='status != null'> AND p.status = #{status} </if>"
            + "<if test='shareStatus != null and shareStatus != \"\"'> AND rs.share_status = #{shareStatus} </if>"
            + "<if test='keyword != null and keyword != \"\"'> "
            + "  AND (p.title LIKE CONCAT('%', #{keyword}, '%') OR p.description LIKE CONCAT('%', #{keyword}, '%')) "
            + "</if></script>")
    long countMyProblems(@Param("ownerId") Long ownerId,
                         @Param("difficulty") Integer difficulty,
                         @Param("status") Integer status,
                         @Param("shareStatus") String shareStatus,
                         @Param("keyword") String keyword);

    /** 个人编程题管理页：分页查询 */
    @Select("<script>SELECT p.id, p.subject_id, p.title, p.description, p.template_code, "
            + "p.difficulty, p.time_limit_ms, p.memory_limit_mb, p.status, p.create_time, p.update_time "
            + "FROM oj_problem p "
            + "INNER JOIN qb_resource_share rs "
            + "  ON rs.resource_type = 'OJ_PROBLEM' AND rs.resource_id = p.id "
            + "WHERE rs.owner_id = #{ownerId} "
            + "<if test='difficulty != null'> AND p.difficulty = #{difficulty} </if>"
            + "<if test='status != null'> AND p.status = #{status} </if>"
            + "<if test='shareStatus != null and shareStatus != \"\"'> AND rs.share_status = #{shareStatus} </if>"
            + "<if test='keyword != null and keyword != \"\"'> "
            + "  AND (p.title LIKE CONCAT('%', #{keyword}, '%') OR p.description LIKE CONCAT('%', #{keyword}, '%')) "
            + "</if> "
            + "ORDER BY p.id DESC LIMIT #{offset}, #{pageSize}</script>")
    List<OjProblem> selectMyProblemsPage(@Param("ownerId") Long ownerId,
                                         @Param("difficulty") Integer difficulty,
                                         @Param("status") Integer status,
                                         @Param("shareStatus") String shareStatus,
                                         @Param("keyword") String keyword,
                                         @Param("offset") long offset,
                                         @Param("pageSize") long pageSize);

    /** 批量聚合提交与通过数（零 N+1），调用方须保证 ids 非空 */
    @Select("<script>SELECT problem_id AS problemId, COUNT(*) AS submitCount, "
            + "SUM(CASE WHEN status = 'AC' THEN 1 ELSE 0 END) AS acceptedCount "
            + "FROM oj_submission WHERE problem_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY problem_id</script>")
    List<ProblemSubmitAggRow> aggSubmissionsByProblemIds(@Param("ids") Collection<Long> ids);

    /** 该题的全部提交次数（含未判完的）。列表侧走 JOIN 聚合，这里是详情页单题用。 */
    @Select("SELECT COUNT(*) FROM oj_submission WHERE problem_id = #{problemId}")
    long countByProblemId(@Param("problemId") Long problemId);

    /** 该题通过的提交次数：多次 AC 各算一次，与列表的"提交通过率"口径一致。 */
    @Select("SELECT COUNT(*) FROM oj_submission WHERE problem_id = #{problemId} AND status = 'AC'")
    long countAcceptedByProblemId(@Param("problemId") Long problemId);
}
