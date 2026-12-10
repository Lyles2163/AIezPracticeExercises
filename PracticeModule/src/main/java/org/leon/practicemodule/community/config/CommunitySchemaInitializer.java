package org.leon.practicemodule.community.config;

import lombok.extern.slf4j.Slf4j;
import org.leon.practicemodule.community.mapper.CommunitySchemaMapper;
import org.leon.practicemodule.community.service.MessageWallService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时幂等确保圈子、班级协作与留言墙所需的全部表已就绪，免去手工跑 SQL 迁移漏表。 */
@Slf4j
@Component
public class CommunitySchemaInitializer implements ApplicationRunner {

    private final CommunitySchemaMapper schemaMapper;
    private final MessageWallService messageWallService;

    public CommunitySchemaInitializer(CommunitySchemaMapper schemaMapper,
                                      MessageWallService messageWallService) {
        this.schemaMapper = schemaMapper;
        this.messageWallService = messageWallService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            schemaMapper.ensureUserProfileExtTable();
            schemaMapper.ensureClassroomTable();
            schemaMapper.ensureClassMemberTable();
            schemaMapper.ensureAssignmentTable();
            schemaMapper.ensureAssignmentQuestionTable();
            schemaMapper.ensureAssignmentSubmissionTable();
            schemaMapper.ensureStudySessionTable();
            schemaMapper.ensurePostTable();
            schemaMapper.ensurePostLikeTable();
            schemaMapper.ensurePostCommentTable();
            schemaMapper.ensureWallNoteTable();
            schemaMapper.ensureWallNoteLikeTable();
            schemaMapper.ensureWallNoteReplyTable();
            schemaMapper.ensureWallNoteReportTable();
            messageWallService.seedStarterNotesIfEmpty();
        } catch (Exception e) {
            log.warn("自动初始化圈子/班级/留言墙表失败（若已手工执行迁移可忽略）: {}", e.getMessage());
        }
    }
}
