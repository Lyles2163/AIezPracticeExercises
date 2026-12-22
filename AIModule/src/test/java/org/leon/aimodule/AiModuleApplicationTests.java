package org.leon.aimodule;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 只验证 Spring 上下文能否装配起来，不连任何外部服务。
 *
 * <p>{@code spring.ai.mcp.client.enabled=false} 必须显式关闭：config/ai_mcp_server.yaml 里
 * MCP 客户端默认开启并会去连 UserModule(8101)/PracticeModule(8102) 的 /sse，
 * 单测环境没有这两个服务，McpClientAutoConfiguration 会一直等到
 * "Failed to wait for the message endpoint" 才失败，把整个 ApplicationContext 拖垮。
 * 生产环境由 MCP_CLIENT_ENABLED 控制，不受这里影响。
 */
@SpringBootTest(properties = {
        "rag.index.auto-create=false",
        "spring.ai.mcp.client.enabled=false"
})
class AiModuleApplicationTests {

    @Test
    void contextLoads() {
    }

}
