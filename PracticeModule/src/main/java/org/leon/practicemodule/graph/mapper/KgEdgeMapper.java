package org.leon.practicemodule.graph.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.graph.pojo.KgEdge;

import java.util.List;

@Mapper
public interface KgEdgeMapper extends BaseMapper<KgEdge> {

    @Select("SELECT * FROM kg_edge WHERE course_id = #{courseId} ORDER BY id ASC")
    List<KgEdge> selectByCourse(@Param("courseId") Long courseId);
}
