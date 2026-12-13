package org.leon.practicemodule.share.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.share.pojo.QbShareReviewLog;

import java.util.List;

@Mapper
public interface ShareReviewLogMapper extends BaseMapper<QbShareReviewLog> {

    @Select("SELECT id, resource_type, resource_id, operator_id, action, from_status, to_status, note, created_at "
            + "FROM qb_share_review_log "
            + "WHERE resource_type = #{resourceType} AND resource_id = #{resourceId} "
            + "ORDER BY created_at DESC, id DESC LIMIT #{limit}")
    List<QbShareReviewLog> selectRecentByResource(@Param("resourceType") String resourceType,
                                                  @Param("resourceId") Long resourceId,
                                                  @Param("limit") int limit);

    @Delete("DELETE FROM qb_share_review_log WHERE resource_type = #{resourceType} AND resource_id = #{resourceId}")
    int deleteByResource(@Param("resourceType") String resourceType,
                         @Param("resourceId") Long resourceId);
}
