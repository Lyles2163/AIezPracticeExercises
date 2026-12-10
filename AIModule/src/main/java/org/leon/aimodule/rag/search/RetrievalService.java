package org.leon.aimodule.rag.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import org.leon.aimodule.rag.config.RagProperties;
import org.leon.aimodule.rag.embedding.EmbeddingGateway;
import org.leon.loggingmodule.model.AiCallEvent;
import org.leon.loggingmodule.recorder.AuditRecorder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * 唯一的检索读入口。权限 filter 只在这里拼装；controller 不得自己构造 ES query。
 * BM25 与 kNN 并行各查一次，再在 Java 侧做 RRF 融合（ES 原生 rrf retriever 需 Platinum+ 许可）。
 */
@Service
public class RetrievalService {

    /**
     * Java 21 虚拟线程执行器：零常驻平台线程开销，专用于让 BM25 与 kNN 两条网络 I/O 并行发起。
     */
    private static final Executor PARALLEL_SEARCH_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final ElasticsearchClient client;
    private final EmbeddingGateway embeddingGateway;
    private final HybridQueryBuilder queryBuilder;
    private final RagProperties props;
    private final AuditRecorder auditRecorder;

    public RetrievalService(ElasticsearchClient client, EmbeddingGateway embeddingGateway,
                            HybridQueryBuilder queryBuilder, RagProperties props) {
        this(client, embeddingGateway, queryBuilder, props, AuditRecorder.noop());
    }

    @Autowired
    public RetrievalService(ElasticsearchClient client, EmbeddingGateway embeddingGateway,
                            HybridQueryBuilder queryBuilder, RagProperties props,
                            @Autowired(required = false) AuditRecorder auditRecorder) {
        this.client = client;
        this.embeddingGateway = embeddingGateway;
        this.queryBuilder = queryBuilder;
        this.props = props;
        this.auditRecorder = auditRecorder != null ? auditRecorder : AuditRecorder.noop();
    }

    public KnowledgeSearchResponse searchKnowledge(String query, SearchOptions options) throws IOException {
        long startNanos = System.nanoTime();
        try {
            float[] queryVector = embedQuery(query);
            List<Query> filters = PermissionFilters.build(
                    options.scopes(), options.ownerName(), options.subjectId());
            String alias = props.getIndex().getKbAlias();
            int window = props.getSearch().getRankWindowSize();

            SearchRequest bm25Request = queryBuilder.bm25Request(alias, query, filters, window);
            SearchRequest knnRequest = queryBuilder.knnRequest(alias, queryVector, filters,
                    props.getSearch(), window);

            DualSearchResult dual = executeParallel(bm25Request, knnRequest);
            SearchResponse<KbChunkDoc> bm25Response = dual.bm25();
            SearchResponse<KbChunkDoc> knnResponse = dual.knn();

            Map<String, KbChunkDoc> docsById = new LinkedHashMap<>();
            List<String> bm25Order = collectOrder(bm25Response, docsById);
            List<String> knnOrder = collectOrder(knnResponse, docsById);
            Map<String, Double> cosineById = knnCosines(knnResponse);
            List<RrfFusion.FusedHit> fused = RrfFusion.fuse(bm25Order, knnOrder,
                    props.getSearch().getRrfRankConstant(), options.topK());

            List<KnowledgeSearchItem> items = new ArrayList<>(fused.size());
            for (RrfFusion.FusedHit hit : fused) {
                KbChunkDoc doc = docsById.get(hit.id());
                if (doc == null) {
                    continue;
                }
                items.add(new KnowledgeSearchItem(
                        doc.getChunkId(), doc.getDocId(), hit.rank(), cosineById.get(hit.id()),
                        doc.getTitle(), doc.getBook(), doc.getChapterPath(),
                        doc.getPageNo(), doc.getContent()));
            }
            // 两条腿并行执行，took 取两次 ES 耗时最大值
            KnowledgeSearchResponse response = new KnowledgeSearchResponse(
                    (int) Math.max(bm25Response.took(), knnResponse.took()),
                    items.isEmpty(), items);
            long costMs = (System.nanoTime() - startNanos) / 1_000_000L;
            auditRecorder.recordAiCall(AiCallEvent.builder()
                    .userName(options.ownerName())
                    .serviceType(AiCallEvent.SERVICE_RAG)
                    .costMs(Math.max(0L, costMs))
                    .status(AiCallEvent.STATUS_DONE)
                    .build());
            return response;
        } catch (IOException | RuntimeException ex) {
            long costMs = (System.nanoTime() - startNanos) / 1_000_000L;
            auditRecorder.recordAiCall(AiCallEvent.builder()
                    .userName(options != null ? options.ownerName() : null)
                    .serviceType(AiCallEvent.SERVICE_RAG)
                    .costMs(Math.max(0L, costMs))
                    .status(AiCallEvent.STATUS_FAILED)
                    .errorMsg(ex.getMessage())
                    .build());
            throw ex;
        }
    }

    /**
     * 调参专用：把两条腿各自的前 50 名摊开，定位是切片、embedding、BM25 还是 RRF 的问题。
     */
    public DebugSearchResponse debugKnowledge(String query, SearchOptions options) throws IOException {
        float[] queryVector = embedQuery(query);
        List<Query> filters = PermissionFilters.build(
                options.scopes(), options.ownerName(), options.subjectId());
        String alias = props.getIndex().getKbAlias();
        int window = props.getSearch().getRankWindowSize();

        SearchRequest bm25Request = queryBuilder.bm25Request(alias, query, filters, window);
        SearchRequest knnRequest = queryBuilder.knnRequest(alias, queryVector, filters,
                props.getSearch(), window);

        DualSearchResult dual = executeParallel(bm25Request, knnRequest);
        SearchResponse<KbChunkDoc> bm25Response = dual.bm25();
        SearchResponse<KbChunkDoc> knnResponse = dual.knn();

        return new DebugSearchResponse(
                (int) Math.max(bm25Response.took(), knnResponse.took()),
                toLegItems(bm25Response, false),
                toLegItems(knnResponse, true));
    }

    private DualSearchResult executeParallel(SearchRequest bm25Request, SearchRequest knnRequest) throws IOException {
        CompletableFuture<SearchResponse<KbChunkDoc>> knnFuture = CompletableFuture.supplyAsync(() -> {
            try {
                return client.search(knnRequest, KbChunkDoc.class);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, PARALLEL_SEARCH_EXECUTOR);

        try {
            SearchResponse<KbChunkDoc> bm25Response = client.search(bm25Request, KbChunkDoc.class);
            SearchResponse<KbChunkDoc> knnResponse = awaitFuture(knnFuture);
            return new DualSearchResult(bm25Response, knnResponse);
        } catch (IOException | RuntimeException e) {
            knnFuture.cancel(true);
            throw e;
        }
    }

    private static SearchResponse<KbChunkDoc> awaitFuture(
            CompletableFuture<SearchResponse<KbChunkDoc>> future) throws IOException {
        try {
            return future.join();
        } catch (CompletionException ce) {
            Throwable cause = ce.getCause();
            if (cause instanceof UncheckedIOException uio) {
                throw uio.getCause();
            }
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IOException("ES 并行检索失败", cause);
        }
    }

    private record DualSearchResult(SearchResponse<KbChunkDoc> bm25, SearchResponse<KbChunkDoc> knn) {
    }

    private List<String> collectOrder(SearchResponse<KbChunkDoc> response, Map<String, KbChunkDoc> docsById) {
        List<String> order = new ArrayList<>();
        for (Hit<KbChunkDoc> hit : response.hits().hits()) {
            KbChunkDoc doc = hit.source();
            if (doc == null || hit.id() == null) {
                continue;
            }
            order.add(hit.id());
            docsById.putIfAbsent(hit.id(), doc);
        }
        return order;
    }

    /**
     * ES 对 cosine 类型的 dense_vector 返回 _score = (1 + cos) / 2，反解即余弦。
     * ES 9.5 起 dense_vector 不再留在 _source 里，所以只能从 kNN 腿取，不能自己点积。
     */
    private Map<String, Double> knnCosines(SearchResponse<KbChunkDoc> knnResponse) {
        Map<String, Double> cosineById = new HashMap<>();
        for (Hit<KbChunkDoc> hit : knnResponse.hits().hits()) {
            if (hit.id() != null && hit.score() != null) {
                cosineById.put(hit.id(), 2 * hit.score() - 1);
            }
        }
        return cosineById;
    }

    private List<DebugLegItem> toLegItems(SearchResponse<KbChunkDoc> response, boolean knnLeg) {
        List<DebugLegItem> items = new ArrayList<>();
        List<Hit<KbChunkDoc>> hits = response.hits().hits();
        for (int i = 0; i < hits.size(); i++) {
            Hit<KbChunkDoc> hit = hits.get(i);
            KbChunkDoc doc = hit.source();
            if (doc == null) {
                continue;
            }
            Double cosine = knnLeg && hit.score() != null ? 2 * hit.score() - 1 : null;
            items.add(new DebugLegItem(doc.getChunkId(), doc.getDocId(), i + 1, hit.score(),
                    cosine, doc.getTitle(), doc.getContent()));
        }
        return items;
    }

    private float[] embedQuery(String query) {
        return embeddingGateway.embed(List.of(query)).get(0);
    }
}
