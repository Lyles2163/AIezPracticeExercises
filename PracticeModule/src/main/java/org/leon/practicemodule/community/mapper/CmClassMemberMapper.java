package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.practicemodule.community.pojo.CmClassMember;

import java.util.Collection;
import java.util.List;

@Mapper
public interface CmClassMemberMapper extends BaseMapper<CmClassMember> {

    record ClassCountRow(Long classId, int cnt) {
    }

    @Select("SELECT * FROM cm_class_member WHERE class_id = #{classId} AND user_id = #{userId} LIMIT 1")
    CmClassMember selectOne(@Param("classId") Long classId, @Param("userId") Long userId);

    @Select("SELECT * FROM cm_class_member WHERE user_id = #{userId} ORDER BY joined_at DESC, id DESC")
    List<CmClassMember> selectByUser(@Param("userId") Long userId);

    @Select("SELECT * FROM cm_class_member WHERE class_id = #{classId} "
            + "ORDER BY CASE WHEN role = 'TEACHER' THEN 0 ELSE 1 END ASC, joined_at ASC, id ASC")
    List<CmClassMember> selectByClass(@Param("classId") Long classId);

    @Select("<script>SELECT class_id AS classId, COUNT(*) AS cnt FROM cm_class_member WHERE class_id IN "
            + "<foreach collection='classIds' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY class_id</script>")
    List<ClassCountRow> countByClassIds(@Param("classIds") Collection<Long> classIds);

    @Select("SELECT COUNT(*) FROM cm_class_member WHERE class_id = #{classId} AND role = 'TEACHER'")
    int countTeachers(@Param("classId") Long classId);

    @Update("UPDATE cm_class_member SET role = #{role} WHERE class_id = #{classId} AND user_id = #{userId}")
    int updateRole(@Param("classId") Long classId, @Param("userId") Long userId, @Param("role") String role);

    @Delete("DELETE FROM cm_class_member WHERE class_id = #{classId} AND user_id = #{userId}")
    int deleteMember(@Param("classId") Long classId, @Param("userId") Long userId);
}
