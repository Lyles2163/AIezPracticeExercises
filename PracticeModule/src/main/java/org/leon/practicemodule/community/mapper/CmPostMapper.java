package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.leon.practicemodule.community.pojo.CmPost;

import java.util.Collection;
import java.util.List;

@Mapper
public interface CmPostMapper extends BaseMapper<CmPost> {

    @Select("<script>SELECT * FROM cm_post WHERE "
            + " (visibility = 'PUBLIC'"
            + " <if test='myClassIds != null and myClassIds.size() > 0'>"
            + "   OR (visibility = 'CLASS' AND class_id IN "
            + "   <foreach collection='myClassIds' item='cid' open='(' separator=',' close=')'>#{cid}</foreach>)"
            + " </if>)"
            + " <if test='cursorId != null'>AND id &lt; #{cursorId}</if>"
            + " ORDER BY id DESC LIMIT #{limit}</script>")
    List<CmPost> selectVisibleFeed(@Param("myClassIds") Collection<Long> myClassIds,
                                   @Param("cursorId") Long cursorId,
                                   @Param("limit") int limit);

    @Select("<script>SELECT * FROM cm_post WHERE class_id = #{classId}"
            + " <if test='cursorId != null'>AND id &lt; #{cursorId}</if>"
            + " ORDER BY id DESC LIMIT #{limit}</script>")
    List<CmPost> selectClassFeed(@Param("classId") Long classId,
                                 @Param("cursorId") Long cursorId,
                                 @Param("limit") int limit);

    @Update("UPDATE cm_post SET like_count = GREATEST(0, like_count + #{delta}), updated_at = NOW() WHERE id = #{postId}")
    int adjustLikeCount(@Param("postId") Long postId, @Param("delta") int delta);

    @Update("UPDATE cm_post SET comment_count = GREATEST(0, comment_count + #{delta}), updated_at = NOW() WHERE id = #{postId}")
    int adjustCommentCount(@Param("postId") Long postId, @Param("delta") int delta);
}
