package org.leon.practicemodule.graph.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.graph.pojo.KgCourse;

import java.util.List;

@Mapper
public interface KgCourseMapper extends BaseMapper<KgCourse> {

    @Select("SELECT * FROM kg_course ORDER BY sort_order ASC, id ASC")
    List<KgCourse> selectAllOrdered();

    @Select("SELECT * FROM kg_course WHERE course_key = #{key} LIMIT 1")
    KgCourse selectByKey(@Param("key") String key);

    @Select("SELECT COUNT(*) FROM kg_course")
    long countAll();
}
