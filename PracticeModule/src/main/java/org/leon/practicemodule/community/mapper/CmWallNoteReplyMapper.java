package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmWallNoteReply;

import java.util.List;

@Mapper
public interface CmWallNoteReplyMapper extends BaseMapper<CmWallNoteReply> {

    @Select("SELECT * FROM cm_wall_note_reply WHERE note_id = #{noteId} ORDER BY id ASC")
    List<CmWallNoteReply> selectByNoteId(@Param("noteId") Long noteId);
}
