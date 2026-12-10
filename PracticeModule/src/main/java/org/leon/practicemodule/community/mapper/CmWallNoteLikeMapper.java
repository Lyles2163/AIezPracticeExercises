package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmWallNoteLike;

import java.util.List;

@Mapper
public interface CmWallNoteLikeMapper extends BaseMapper<CmWallNoteLike> {

    @Select("SELECT * FROM cm_wall_note_like WHERE note_id = #{noteId} AND user_id = #{userId} LIMIT 1")
    CmWallNoteLike selectOne(@Param("noteId") Long noteId, @Param("userId") Long userId);

    @Select("SELECT note_id FROM cm_wall_note_like WHERE user_id = #{userId}")
    List<Long> selectLikedNoteIds(@Param("userId") Long userId);

    @Delete("DELETE FROM cm_wall_note_like WHERE note_id = #{noteId} AND user_id = #{userId}")
    int deleteOne(@Param("noteId") Long noteId, @Param("userId") Long userId);
}
