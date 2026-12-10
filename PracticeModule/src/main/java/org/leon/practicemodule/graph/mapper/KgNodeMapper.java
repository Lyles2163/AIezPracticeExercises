package org.leon.practicemodule.graph.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.graph.pojo.KgNode;

import java.util.List;

@Mapper
public interface KgNodeMapper extends BaseMapper<KgNode> {

    @Select("SELECT * FROM kg_node WHERE course_id = #{courseId} AND (creator_id = 0 OR creator_id = #{userId}) "
            + "ORDER BY chapter_no ASC, sort_order ASC, id ASC")
    List<KgNode> selectVisibleByCourse(@Param("courseId") Long courseId, @Param("userId") Long userId);

    @Select("SELECT * FROM kg_node WHERE creator_id = 0 OR creator_id = #{userId} ORDER BY course_id ASC, chapter_no ASC, sort_order ASC")
    List<KgNode> selectAllVisible(@Param("userId") Long userId);
}
