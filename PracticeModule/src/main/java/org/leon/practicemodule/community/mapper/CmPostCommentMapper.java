package org.leon.practicemodule.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.community.pojo.CmPostComment;

import java.util.Collection;
import java.util.List;

@Mapper
public interface CmPostCommentMapper extends BaseMapper<CmPostComment> {

    @Select("<script>SELECT * FROM cm_post_comment WHERE post_id IN "
            + "<foreach collection='postIds' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "ORDER BY id ASC</script>")
    List<CmPostComment> selectByPostIds(@Param("postIds") Collection<Long> postIds);

    @Delete("DELETE FROM cm_post_comment WHERE post_id = #{postId}")
    int deleteByPostId(@Param("postId") Long postId);
}
