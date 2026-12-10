package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.practicemodule.community.pojo.CmWallNote;

import java.util.List;

@Mapper
public interface CmWallNoteMapper extends BaseMapper<CmWallNote> {

    @Select("SELECT * FROM cm_wall_note WHERE status = 1 ORDER BY featured DESC, id DESC LIMIT #{limit}")
    List<CmWallNote> selectActiveNotes(@Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM cm_wall_note")
    long countAllNotes();

    @Update("UPDATE cm_wall_note SET pos_x = #{posX}, pos_y = #{posY}, updated_at = NOW() WHERE id = #{id}")
    int updatePosition(@Param("id") Long id, @Param("posX") int posX, @Param("posY") int posY);

    @Update("UPDATE cm_wall_note SET like_count = GREATEST(0, like_count + #{delta}), updated_at = NOW() WHERE id = #{id}")
    int adjustLikeCount(@Param("id") Long id, @Param("delta") int delta);

    @Update("UPDATE cm_wall_note SET reply_count = GREATEST(0, reply_count + #{delta}), updated_at = NOW() WHERE id = #{id}")
    int adjustReplyCount(@Param("id") Long id, @Param("delta") int delta);

    @Update("UPDATE cm_wall_note SET report_count = report_count + 1, updated_at = NOW() WHERE id = #{id}")
    int incrementReportCount(@Param("id") Long id);

    @Update("UPDATE cm_wall_note SET featured = #{featured}, card_style = #{cardStyle}, updated_at = NOW() WHERE id = #{id}")
    int updateFeatured(@Param("id") Long id, @Param("featured") int featured, @Param("cardStyle") String cardStyle);

    @Update("UPDATE cm_wall_note SET status = 0, updated_at = NOW() WHERE id = #{id}")
    int softDelete(@Param("id") Long id);
}
