package org.leon.practicemodule.graph.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.graph.pojo.KgChapter;

import java.util.List;

@Mapper
public interface KgChapterMapper extends BaseMapper<KgChapter> {

    @Select("SELECT * FROM kg_chapter WHERE course_id = #{courseId} ORDER BY chapter_no ASC")
    List<KgChapter> selectByCourse(@Param("courseId") Long courseId);

    @Select("SELECT * FROM kg_chapter ORDER BY course_id ASC, chapter_no ASC")
    List<KgChapter> selectAll();
}
