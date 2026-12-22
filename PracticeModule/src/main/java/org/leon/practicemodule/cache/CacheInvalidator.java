package org.leon.practicemodule.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 写路径失效集中在这里：所有「数据被改了」的地方只调一个方法，
 * 不各自拼 key，避免漏删导致的脏读。失效失败只记日志，不回滚业务事务。
 *
 * <p>性能与事务边界：
 * <ul>
 *   <li>当处于活跃的 Spring 事务内时，自动延迟到 {@code afterCommit} 再执行 Redis 失效，
 *       避免在 MySQL 事务连接占用期间做网络 I/O，同时防止回滚造成无谓缓存抖动；</li>
 *   <li>交题/自评/收藏/标掌握等高频写路径只做精确 key {@code DEL}，绝不触发全库 {@code SCAN}；</li>
 *   <li>题库按科目整库缓存后，题目增删改/批量导入只精准失效目标科目的 2 个 key（目录 + Hash），
 *       不再用 {@code evictPrefix} 误伤全站其他科目。</li>
 * </ul>
 *
 * <p>边界：本类只管 PracticeModule（Redis db=1）。UserModule（db=2）与 AIModule（db=3）
 * 的缓存由各自模块在自己的写路径里失效，跨模块不互相 delete —— 连的不是同一个库。
 */
@Slf4j
@Component
public class CacheInvalidator {

    private final PracticeCache cache;

    public CacheInvalidator(PracticeCache cache) {
        this.cache = cache;
    }

    /** 题目被新增/编辑/上下架/删除 */
    public void onQuestionChanged(Long questionId, Long subjectId) {
        runAfterCommitOrNow(() -> {
            Long targetSubjectId = subjectId;
            if (questionId != null) {
                String qidStr = String.valueOf(questionId);
                if (targetSubjectId == null) {
                    String mapped = cache.hGetRaw(CacheKeys.Q2SUBJ, qidStr);
                    if (mapped != null) {
                        try {
                            targetSubjectId = Long.parseLong(mapped);
                        } catch (NumberFormatException ignored) {
                            // 忽略非法映射
                        }
                    }
                }
                cache.hDelete(CacheKeys.Q2SUBJ, qidStr);
            }
            evictSubjectBank(targetSubjectId);
            onSubjectContentChangedInternal(targetSubjectId);
        });
    }

    /** 题目批量导入/批量编辑后，仅精准作废本科目整库缓存，绝不扫全库、不误伤其他科目 */
    public void onQuestionBatchChanged(Long subjectId) {
        runAfterCommitOrNow(() -> {
            evictSubjectBank(subjectId);
            onSubjectContentChangedInternal(subjectId);
        });
    }

    /** 已知确切题目 id 的批量删除（科目级联删除）：批量 HDEL q2subj + 精准失效本科目整库 */
    public void onQuestionsDeleted(Collection<Long> questionIds, Long subjectId) {
        List<String> qidFields = toFieldList(questionIds);
        runAfterCommitOrNow(() -> {
            if (!qidFields.isEmpty()) {
                cache.hDelete(CacheKeys.Q2SUBJ, qidFields);
            }
            evictSubjectInternal(subjectId);
        });
    }

    /** 科目本身被新建/编辑/停用/删除（含共享审核状态变化） */
    public void onSubjectChanged(Long subjectId) {
        runAfterCommitOrNow(() -> evictSubjectInternal(subjectId));
    }

    /**
     * 提交作答 / 自评 / 收藏 / 错题状态变化：高频写路径，只做 1 次精确 DEL（0 次 SCAN）。
     * 社区排行榜（90s TTL）与班级概览（60s TTL）本就是短 TTL 弱一致聚合，不在每答一题时全库 SCAN。
     */
    public void onUserActivityChanged(Long userId) {
        if (userId == null) {
            return;
        }
        int currentYear = LocalDate.now().getYear();
        runAfterCommitOrNow(() -> cache.evict(
                CacheKeys.subjectList(userId),
                CacheKeys.activity(userId, null),
                CacheKeys.activity(userId, currentYear)
        ));
    }

    /** 用户重置某科目刷题进度：精准失效该用户在该科目的水位缓存 */
    public void onUserSubjectReset(Long userId, Long subjectId) {
        if (userId == null || subjectId == null) {
            return;
        }
        runAfterCommitOrNow(() -> cache.evict(CacheKeys.resetWatermark(userId, subjectId)));
    }

    /** 班级/成员/作业/打卡变化 */
    public void onClassChanged(Long classId) {
        runAfterCommitOrNow(() -> {
            cache.evictPrefix(CacheKeys.CLASS_OVERVIEW);
            if (classId != null) {
                cache.evictPrefix(CacheKeys.CLASS_DETAIL + classId + ":");
                cache.evictPrefix(CacheKeys.LEADERBOARD + classId + ":");
            } else {
                cache.evictPrefix(CacheKeys.CLASS_DETAIL);
            }
        });
    }

    /** 帖子、评论、点赞变化 */
    public void onPostChanged() {
        runAfterCommitOrNow(() -> cache.evictPrefix(CacheKeys.POST_FEED));
    }

    private void evictSubjectBank(Long subjectId) {
        if (subjectId != null) {
            cache.evict(CacheKeys.subjectIndex(subjectId), CacheKeys.subjectBank(subjectId));
        }
    }

    private void evictSubjectInternal(Long subjectId) {
        if (subjectId != null) {
            cache.evict(
                    CacheKeys.subject(subjectId),
                    CacheKeys.subjectCount(subjectId),
                    CacheKeys.subjectIndex(subjectId),
                    CacheKeys.subjectBank(subjectId)
            );
        }
        cache.evictPrefix(CacheKeys.SUBJECT_LIST);
        cache.evictPrefix(CacheKeys.CLASS_OVERVIEW);
        cache.evictPrefix(CacheKeys.POST_FEED);
    }

    private void onSubjectContentChangedInternal(Long subjectId) {
        if (subjectId != null) {
            cache.evict(CacheKeys.subjectCount(subjectId));
        }
        cache.evictPrefix(CacheKeys.SUBJECT_LIST);
        cache.evictPrefix(CacheKeys.POST_FEED);
    }

    private static List<String> toFieldList(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<String> fields = new ArrayList<>(ids.size());
        for (Long id : ids) {
            if (id != null) {
                fields.add(String.valueOf(id));
            }
        }
        return fields;
    }

    private static void runAfterCommitOrNow(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        action.run();
                    } catch (Exception e) {
                        log.warn("事务提交后缓存失效失败，忽略 err={}", e.getMessage());
                    }
                }
            });
            return;
        }
        action.run();
    }
}
