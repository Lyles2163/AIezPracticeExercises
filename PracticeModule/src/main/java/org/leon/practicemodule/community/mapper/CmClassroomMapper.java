package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmClassroom;

import java.util.Collection;
import java.util.List;

@Mapper
public interface CmClassroomMapper extends BaseMapper<CmClassroom> {

    @Select("SELECT * FROM cm_classroom WHERE invite_code = #{code} AND status = 1 LIMIT 1")
    CmClassroom selectByInviteCode(@Param("code") String code);

    @Select("SELECT * FROM cm_classroom WHERE status = 1 AND is_public = 1 ORDER BY id DESC LIMIT #{limit}")
    List<CmClassroom> selectPublicClasses(@Param("limit") int limit);

    @Select("<script>SELECT * FROM cm_classroom WHERE status = 1 AND id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach>"
            + " ORDER BY id DESC</script>")
    List<CmClassroom> selectActiveByIds(@Param("ids") Collection<Long> ids);

    @Select("SELECT COUNT(*) FROM cm_classroom WHERE invite_code = #{code}")
    long countByInviteCode(@Param("code") String code);
}
