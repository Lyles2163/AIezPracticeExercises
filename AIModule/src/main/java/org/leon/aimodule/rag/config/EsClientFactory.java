package org.leon.aimodule.rag.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.message.BasicHeader;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Base64;

@Slf4j
public final class EsClientFactory {

    private EsClientFactory() {
    }

    public static ElasticsearchClient create(RagProperties.Elasticsearch props) throws Exception {
        URI uri = URI.create(props.getUris());
        Rest5ClientBuilder builder = Rest5Client.builder(uri);

        // 仅在 HTTPS 且本地存在 CA 证书文件时加载自定义信任库：
        // - 内网 HTTP（http://127.0.0.1:9200）免证书直连；
        // - ES 未部署 / 证书路径不存在时仅打 WARN 跳过，避免启动期 NoSuchFileException 把整个 AIModule 拖死
        //   （检索本身已由 IndexBootstrap & ChatStreamService 做容错降级，支持 ES 按需启停）。
        String caCertPath = props.getCaCertPath();
        if ("https".equalsIgnoreCase(uri.getScheme()) && caCertPath != null && !caCertPath.isBlank()) {
            Path certFile = Path.of(caCertPath);
            if (Files.isRegularFile(certFile)) {
                builder.setSSLContext(sslContext(caCertPath));
            } else {
                log.warn("[RAG] ES CA 证书文件不存在（{}），已跳过自定义 TLS 信任库；"
                        + "如需启用 HTTPS ES 请通过 ES_CA_CERT 指定证书路径，或改用内网 HTTP", caCertPath);
            }
        }

        if (props.getUsername() != null && !props.getUsername().isBlank()) {
            String password = props.getPassword() == null ? "" : props.getPassword();
            builder.setDefaultHeaders(new Header[]{basicAuth(props.getUsername(), password)});
        }

        Rest5Client rest5 = builder.build();
        ElasticsearchTransport transport = new Rest5ClientTransport(rest5, new JacksonJsonpMapper());
        return new ElasticsearchClient(transport);
    }

    public static SSLContext sslContext(String caCertPath) throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        Certificate ca;
        try (InputStream in = Files.newInputStream(Path.of(caCertPath))) {
            ca = cf.generateCertificate(in);
        }
        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);
        trustStore.setCertificateEntry("es-ca", ca);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, tmf.getTrustManagers(), null);
        return context;
    }

    static Header basicAuth(String username, String password) {
        String raw = username + ":" + password;
        return new BasicHeader("Authorization",
                "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8)));
    }
}
