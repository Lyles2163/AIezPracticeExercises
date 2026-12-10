package org.leon.aimodule.rag.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.aimodule.rag.config.RagProperties;
import org.leon.aimodule.rag.embedding.EmbeddingGateway;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RetrievalServiceParallelTest {

    @SuppressWarnings("unchecked")
    @Test
    @DisplayName("BM25 与 kNN 两条检索应并行发起而非串行等待")
    void bm25AndKnnRunConcurrently() throws Exception {
        ElasticsearchClient client = mock(ElasticsearchClient.class);
        EmbeddingGateway embeddingGateway = mock(EmbeddingGateway.class);
        when(embeddingGateway.embed(List.of("快排"))).thenReturn(List.of(new float[1024]));

        CountDownLatch bothEntered = new CountDownLatch(2);
        SearchResponse<KbChunkDoc> emptyResp = mock(SearchResponse.class);
        HitsMetadata<KbChunkDoc> emptyHits = mock(HitsMetadata.class);
        when(emptyHits.hits()).thenReturn(List.of());
        when(emptyResp.hits()).thenReturn(emptyHits);
        when(emptyResp.took()).thenReturn(15L);

        when(client.search(any(SearchRequest.class), eq(KbChunkDoc.class))).thenAnswer(inv -> {
            bothEntered.countDown();
            // 如果是串行执行，第一次调用会卡死直到超时；只有并行执行才能双双放行
            assertTrue(bothEntered.await(3, TimeUnit.SECONDS), "两条检索未并发进入");
            return emptyResp;
        });

        RetrievalService service = new RetrievalService(
                client, embeddingGateway, new HybridQueryBuilder(), new RagProperties());

        KnowledgeSearchResponse resp = service.searchKnowledge("快排",
                new SearchOptions("alice", List.of("official"), 1L, 6));

        assertTrue(resp.empty());
        assertEquals(15, resp.took());
    }

    @Test
    @DisplayName("并行分支抛出 IOException 时应准确向上传播原始 IOException")
    void propagatesIoExceptionFromParallelBranch() throws Exception {
        ElasticsearchClient client = mock(ElasticsearchClient.class);
        EmbeddingGateway embeddingGateway = mock(EmbeddingGateway.class);
        when(embeddingGateway.embed(List.of("快排"))).thenReturn(List.of(new float[1024]));

        when(client.search(any(SearchRequest.class), eq(KbChunkDoc.class)))
                .thenThrow(new IOException("ES unavailable"));

        RetrievalService service = new RetrievalService(
                client, embeddingGateway, new HybridQueryBuilder(), new RagProperties());

        IOException thrown = assertThrows(IOException.class, () -> service.searchKnowledge(
                "快排", new SearchOptions("alice", List.of("official"), 1L, 6)));
        assertTrue(thrown.getMessage().contains("ES unavailable"));
    }
}
