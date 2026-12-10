package org.leon.aimodule.rag.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class EsClientFactoryTest {

    @Test
    @DisplayName("内网 HTTP 无证书模式可正常创建客户端")
    void createsClientForPlainHttpWithoutCert() throws Exception {
        RagProperties.Elasticsearch props = new RagProperties.Elasticsearch();
        props.setUris("http://127.0.0.1:9200");
        props.setUsername("");
        props.setPassword("");
        props.setCaCertPath("");

        try (ElasticsearchClient client = EsClientFactory.create(props)) {
            assertNotNull(client);
        }
    }

    @Test
    @DisplayName("HTTPS 证书文件不存在时降级跳过而非启动崩溃")
    void skipsMissingCaCertWithoutThrowing() throws Exception {
        RagProperties.Elasticsearch props = new RagProperties.Elasticsearch();
        props.setUris("https://127.0.0.1:9200");
        props.setUsername("elastic");
        props.setPassword("secret");
        props.setCaCertPath("/non-existent-path/http_ca.crt");

        try (ElasticsearchClient client = EsClientFactory.create(props)) {
            assertNotNull(client);
        }
    }
}
