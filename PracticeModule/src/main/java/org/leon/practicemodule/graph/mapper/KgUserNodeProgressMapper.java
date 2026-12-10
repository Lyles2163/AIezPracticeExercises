package org.leon.practicemodule.graph.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.graph.pojo.KgUserNodeProgress;

import java.util.List;

@Mapper
public interface KgUserNodeProgressMapper extends BaseMapper<KgUserNodeProgress> {

    @Select("SELECT * FROM kg_user_node_progress WHERE user_id = #{userId} AND course_id = #{courseId}")
    List<KgUserNodeProgress> selectByUserAndCourse(@Param("userId") Long userId, @Param("courseId") Long courseId);

    @Select("SELECT * FROM kg_user_node_progress WHERE user_id = #{userId}")
    List<KgUserNodeProgress> selectByUser(@Param("userId") Long userId);

    @Select("SELECT * FROM kg_user_node_progress WHERE user_id = #{userId} AND node_id = #{nodeId} LIMIT 1")
    KgUserNodeProgress selectOne(@Param("userId") Long userId, @Param("nodeId") Long nodeId);

    @Delete("DELETE FROM kg_user_node_progress WHERE user_id = #{userId} AND node_id = #{nodeId}")
    int deleteOne(@Param("userId") Long userId, @Param("nodeId") Long nodeId);
}
