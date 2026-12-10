package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmPostLike;

import java.util.Collection;
import java.util.List;

@Mapper
public interface CmPostLikeMapper extends BaseMapper<CmPostLike> {

    @Select("SELECT * FROM cm_post_like WHERE post_id = #{postId} AND user_id = #{userId} LIMIT 1")
    CmPostLike selectOne(@Param("postId") Long postId, @Param("userId") Long userId);

    @Select("<script>SELECT * FROM cm_post_like WHERE post_id IN "
            + "<foreach collection='postIds' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "ORDER BY id ASC</script>")
    List<CmPostLike> selectByPostIds(@Param("postIds") Collection<Long> postIds);

    @Select("SELECT * FROM cm_post_like WHERE post_id = #{postId} ORDER BY id ASC")
    List<CmPostLike> selectByPostId(@Param("postId") Long postId);

    @Delete("DELETE FROM cm_post_like WHERE post_id = #{postId} AND user_id = #{userId}")
    int deleteOne(@Param("postId") Long postId, @Param("userId") Long userId);

    @Delete("DELETE FROM cm_post_like WHERE post_id = #{postId}")
    int deleteByPostId(@Param("postId") Long postId);
}
