package org.leon.practicemodule.graph.config;

import lombok.extern.slf4j.Slf4j;
import org.leon.practicemodule.graph.mapper.GraphSchemaMapper;
import org.leon.practicemodule.graph.service.KnowledgeGraphService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时幂等确保知识图谱 5 张表已就绪，并写入高数/算法/Java 内置图谱。 */
@Slf4j
@Component
public class GraphSchemaInitializer implements ApplicationRunner {

    private final GraphSchemaMapper schemaMapper;
    private final KnowledgeGraphService graphService;

    public GraphSchemaInitializer(GraphSchemaMapper schemaMapper,
                                  KnowledgeGraphService graphService) {
        this.schemaMapper = schemaMapper;
        this.graphService = graphService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            schemaMapper.ensureCourseTable();
            schemaMapper.ensureChapterTable();
            schemaMapper.ensureNodeTable();
            schemaMapper.ensureEdgeTable();
            schemaMapper.ensureProgressTable();
            graphService.seedDefaultCoursesIfEmpty();
        } catch (Exception e) {
            log.warn("自动初始化知识图谱表失败（若已手工执行迁移可忽略）: {}", e.getMessage());
        }
    }
}
