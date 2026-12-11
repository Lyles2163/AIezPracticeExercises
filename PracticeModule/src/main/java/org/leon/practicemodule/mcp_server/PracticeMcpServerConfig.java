package org.leon.practicemodule.mcp_server;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把刷题模块带 {@code @Tool} 注解的个人题库工具注册到 Spring AI MCP Server。
 */
@Configuration
public class PracticeMcpServerConfig {

    @Bean
    public ToolCallbackProvider practiceToolCallbackProvider(PracticeQuestionBankMcpTools tools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(tools)
                .build();
    }
}
