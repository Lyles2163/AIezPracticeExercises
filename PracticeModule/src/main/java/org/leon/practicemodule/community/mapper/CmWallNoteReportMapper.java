package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmWallNoteReport;

import java.util.List;

@Mapper
public interface CmWallNoteReportMapper extends BaseMapper<CmWallNoteReport> {

    @Select("SELECT * FROM cm_wall_note_report WHERE note_id = #{noteId} AND reporter_id = #{userId} LIMIT 1")
    CmWallNoteReport selectOne(@Param("noteId") Long noteId, @Param("userId") Long userId);

    @Select("SELECT note_id FROM cm_wall_note_report WHERE reporter_id = #{userId}")
    List<Long> selectReportedNoteIds(@Param("userId") Long userId);
}
