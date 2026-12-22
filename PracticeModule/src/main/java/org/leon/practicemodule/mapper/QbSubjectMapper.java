package org.leon.practicemodule.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.pojo.QbSubject;

import java.util.Collection;
import java.util.List;

@Mapper
public interface QbSubjectMapper extends BaseMapper<QbSubject> {

    /** 启用中的全部科目，按 sort_order 升序（保留供历史集成测试使用） */
    @Select("SELECT id, name, owner_id, subject_key, icon, description, sort_order, status "
            + "FROM qb_subject WHERE status = 1 ORDER BY sort_order ASC, id ASC")
    List<QbSubject> selectEnabledSubjects();

    /**
     * 需要启动预热的公共内置科目与已过审共享科目 ID。
     * 不预热未共享的冷个人题库，避免在 128MB Redis 中挤占热题内存；个人题库在首次进科时整科加载。
     */
    @Select("SELECT id FROM qb_subject WHERE status = 1 "
            + "AND ((owner_id = 1 AND (subject_key IS NULL OR subject_key NOT LIKE 'u1\\_%')) "
            + "     OR id IN (SELECT resource_id FROM qb_resource_share "
            + "               WHERE resource_type = 'SUBJECT' AND share_status = 'APPROVED')) "
            + "ORDER BY sort_order ASC, id ASC")
    List<Long> selectWarmupSubjectIds();

    /**
     * 对当前用户可见的启用科目：公共只读科目、已审核共享的社区科目 与 当前用户自己的个人科目。
     * 注意：当 admin（id=1）自建个人科目时其 subject_key 以 u1_ 开头，未过审共享前其他用户不可见。
     * 排序：内置公共科目在前，审核通过的共享科目其次，本人私有科目在后。
     */
    @Select("SELECT id, name, owner_id, subject_key, icon, description, sort_order, status "
            + "FROM qb_subject WHERE status = 1 "
            + "AND ((owner_id = 1 AND (subject_key IS NULL OR subject_key NOT LIKE 'u1\\_%')) "
            + "     OR owner_id = #{userId} "
            + "     OR id IN (SELECT resource_id FROM qb_resource_share "
            + "               WHERE resource_type = 'SUBJECT' AND share_status = 'APPROVED')) "
            + "ORDER BY CASE "
            + "  WHEN owner_id = 1 AND (subject_key IS NULL OR subject_key NOT LIKE 'u1\\_%') THEN 0 "
            + "  WHEN owner_id <> #{userId} THEN 1 "
            + "  ELSE 2 END ASC, "
            + "sort_order ASC, id ASC")
    List<QbSubject> selectVisibleEnabledSubjects(@Param("userId") Long userId);

    /** 当前用户创建的全部个人科目（含停用，按更新时间/ID倒序供管理页使用；排除公共只读科目） */
    @Select("SELECT id, name, owner_id, subject_key, icon, description, sort_order, status, created_at, updated_at "
            + "FROM qb_subject WHERE owner_id = #{userId} "
            + "AND NOT (owner_id = 1 AND (subject_key IS NULL OR subject_key NOT LIKE 'u1\\_%')) "
            + "ORDER BY sort_order ASC, id DESC")
    List<QbSubject> selectPersonalSubjects(@Param("userId") Long userId);

    /** 系统管理员专用：查出全部题库科目（含内置公共、他人个人及已停用科目），用于题库删除与清理管理页 */
    @Select("SELECT id, name, owner_id, subject_key, icon, description, sort_order, status, created_at, updated_at "
            + "FROM qb_subject "
            + "ORDER BY CASE "
            + "  WHEN owner_id = 1 AND (subject_key IS NULL OR subject_key NOT LIKE 'u1\\_%') THEN 0 "
            + "  ELSE 1 END ASC, sort_order ASC, id DESC")
    List<QbSubject> selectAllSubjectsForManage();

    /** 一次查出多个科目的全部套卷数（不限 owner_id），供删除确认与题库清理页展示 */
    @Select("<script>SELECT subject_id AS subjectId, COUNT(*) AS cnt FROM qb_paper "
            + "WHERE subject_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY subject_id</script>")
    List<StatCountRow> countAllPaperRows(@Param("ids") Collection<Long> ids);

    /** 一次查出多个科目的全部题目数（含停用），个人题库管理页使用 */
    @Select("<script>SELECT subject_id AS subjectId, COUNT(*) AS cnt FROM qb_question "
            + "WHERE subject_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY subject_id</script>")
    List<StatCountRow> countAllQuestionRows(@Param("ids") Collection<Long> ids);

    /** 一次查出多个科目的个人套卷数（含停用），个人题库管理页使用 */
    @Select("<script>SELECT subject_id AS subjectId, COUNT(*) AS cnt FROM qb_paper "
            + "WHERE owner_id = #{ownerId} AND subject_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY subject_id</script>")
    List<StatCountRow> countPersonalPaperRows(@Param("ownerId") Long ownerId,
                                              @Param("ids") Collection<Long> ids);

    /** 按 id 取科目名，AI 错题列表里要展示科目名。科目不存在时返回 null。 */
    @Select("SELECT name FROM qb_subject WHERE id = #{id}")
    String selectNameById(@Param("id") Long id);

    /**
     * 一次查出多个科目的启用题目数。
     * mapper 只吐投影行，转 Map 是服务的职责——聚合语义留在服务里，
     * 免得"返回 Map 还是 List"在每个查询上重新吵一次。
     */
    @Select("<script>SELECT subject_id AS subjectId, COUNT(*) AS cnt FROM qb_question "
            + "WHERE status = 1 AND subject_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY subject_id</script>")
    List<StatCountRow> countEnabledQuestionRows(@Param("ids") Collection<Long> ids);
}
