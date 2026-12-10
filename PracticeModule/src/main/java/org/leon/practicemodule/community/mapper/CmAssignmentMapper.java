package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.practicemodule.community.pojo.CmAssignment;

import java.util.Collection;
import java.util.List;

@Mapper
public interface CmAssignmentMapper extends BaseMapper<CmAssignment> {

    record ClassCountRow(Long classId, int cnt) {
    }

    @Select("SELECT * FROM cm_assignment WHERE class_id = #{classId} ORDER BY created_at DESC, id DESC")
    List<CmAssignment> selectByClass(@Param("classId") Long classId);

    @Select("<script>SELECT class_id AS classId, COUNT(*) AS cnt FROM cm_assignment WHERE class_id IN "
            + "<foreach collection='classIds' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY class_id</script>")
    List<ClassCountRow> countByClassIds(@Param("classIds") Collection<Long> classIds);

    @Update("UPDATE cm_assignment SET status = #{status}, updated_at = NOW() WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") String status);
}
