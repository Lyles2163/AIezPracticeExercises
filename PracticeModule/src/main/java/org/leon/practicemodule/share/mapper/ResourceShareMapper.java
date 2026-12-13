package org.leon.practicemodule.share.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.leon.practicemodule.share.pojo.QbResourceShare;

import java.util.Collection;
import java.util.List;

@Mapper
public interface ResourceShareMapper extends BaseMapper<QbResourceShare> {

    @Select("SELECT id, resource_type, resource_id, owner_id, share_status, submit_note, "
            + "reviewer_id, review_note, submitted_at, reviewed_at, created_at, updated_at "
            + "FROM qb_resource_share "
            + "WHERE resource_type = #{resourceType} AND resource_id = #{resourceId} LIMIT 1")
    QbResourceShare selectByResource(@Param("resourceType") String resourceType,
                                     @Param("resourceId") Long resourceId);

    @Select("<script>SELECT id, resource_type, resource_id, owner_id, share_status, submit_note, "
            + "reviewer_id, review_note, submitted_at, reviewed_at, created_at, updated_at "
            + "FROM qb_resource_share WHERE resource_type = #{resourceType} AND resource_id IN "
            + "<foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach></script>")
    List<QbResourceShare> selectByResources(@Param("resourceType") String resourceType,
                                            @Param("ids") Collection<Long> ids);

    @Select("SELECT COUNT(*) FROM qb_resource_share "
            + "WHERE resource_type = #{resourceType} AND resource_id = #{resourceId} "
            + "AND share_status = 'APPROVED'")
    long countApproved(@Param("resourceType") String resourceType,
                       @Param("resourceId") Long resourceId);

    @Select("SELECT COUNT(*) FROM qb_resource_share WHERE share_status = #{status}")
    long countByStatus(@Param("status") String status);

    @Select("SELECT COUNT(*) FROM qb_resource_share "
            + "WHERE share_status = #{status} AND resource_type = #{resourceType}")
    long countByStatusAndType(@Param("status") String status,
                              @Param("resourceType") String resourceType);

    @Select("<script>SELECT COUNT(*) FROM qb_resource_share rs "
            + "LEFT JOIN qb_subject s ON rs.resource_type = 'SUBJECT' AND rs.resource_id = s.id "
            + "LEFT JOIN oj_problem p ON rs.resource_type = 'OJ_PROBLEM' AND rs.resource_id = p.id "
            + "WHERE ( (rs.resource_type = 'SUBJECT' AND s.id IS NOT NULL) "
            + "     OR (rs.resource_type = 'OJ_PROBLEM' AND p.id IS NOT NULL) ) "
            + "<if test='status != null and status != \"\"'> AND rs.share_status = #{status} </if>"
            + "<if test='status == null or status == \"\"'> AND rs.share_status IN ('PENDING', 'APPROVED', 'REJECTED') </if>"
            + "<if test='resourceType != null and resourceType != \"\"'> AND rs.resource_type = #{resourceType} </if>"
            + "<if test='keyword != null and keyword != \"\"'> "
            + "  AND (s.name LIKE CONCAT('%', #{keyword}, '%') OR p.title LIKE CONCAT('%', #{keyword}, '%') "
            + "       OR rs.submit_note LIKE CONCAT('%', #{keyword}, '%')) "
            + "</if></script>")
    long countAdminRequests(@Param("status") String status,
                            @Param("resourceType") String resourceType,
                            @Param("keyword") String keyword);

    @Select("<script>SELECT rs.id, rs.resource_type, rs.resource_id, rs.owner_id, rs.share_status, "
            + "rs.submit_note, rs.reviewer_id, rs.review_note, rs.submitted_at, rs.reviewed_at, "
            + "rs.created_at, rs.updated_at "
            + "FROM qb_resource_share rs "
            + "LEFT JOIN qb_subject s ON rs.resource_type = 'SUBJECT' AND rs.resource_id = s.id "
            + "LEFT JOIN oj_problem p ON rs.resource_type = 'OJ_PROBLEM' AND rs.resource_id = p.id "
            + "WHERE ( (rs.resource_type = 'SUBJECT' AND s.id IS NOT NULL) "
            + "     OR (rs.resource_type = 'OJ_PROBLEM' AND p.id IS NOT NULL) ) "
            + "<if test='status != null and status != \"\"'> AND rs.share_status = #{status} </if>"
            + "<if test='status == null or status == \"\"'> AND rs.share_status IN ('PENDING', 'APPROVED', 'REJECTED') </if>"
            + "<if test='resourceType != null and resourceType != \"\"'> AND rs.resource_type = #{resourceType} </if>"
            + "<if test='keyword != null and keyword != \"\"'> "
            + "  AND (s.name LIKE CONCAT('%', #{keyword}, '%') OR p.title LIKE CONCAT('%', #{keyword}, '%') "
            + "       OR rs.submit_note LIKE CONCAT('%', #{keyword}, '%')) "
            + "</if> "
            + "ORDER BY CASE WHEN rs.share_status = 'PENDING' THEN 0 ELSE 1 END ASC, "
            + "COALESCE(rs.submitted_at, rs.updated_at) DESC, rs.id DESC "
            + "LIMIT #{offset}, #{pageSize}</script>")
    List<QbResourceShare> selectAdminRequestsPage(@Param("status") String status,
                                                  @Param("resourceType") String resourceType,
                                                  @Param("keyword") String keyword,
                                                  @Param("offset") long offset,
                                                  @Param("pageSize") long pageSize);

    @Delete("DELETE FROM qb_resource_share WHERE resource_type = #{resourceType} AND resource_id = #{resourceId}")
    int deleteByResource(@Param("resourceType") String resourceType,
                         @Param("resourceId") Long resourceId);
}
