-- 2026-12-17 刷题读路径索引补强（可选，供 review 后手工执行；本次改动未执行任何 DDL）
--
-- 目标库：ezpracticeexercises（MySQL 9.1.0）
--
-- 背景：本次已用 Redis 缓存把「下一题」从 6~9 条 SQL 降到约 2 条，但下面两条 SQL
-- 仍在每次请求都要真跑，且现有索引不能完整覆盖其过滤条件：
--
-- 1) QbQuestionMapper.selectFirstUnansweredQuestionId（顺序断点，每次取题必跑）
--    SELECT q.id FROM qb_question q
--    WHERE q.subject_id=? AND q.status=1
--      AND NOT EXISTS (SELECT 1 FROM qb_user_answer_record r
--                      WHERE r.user_id=? AND r.subject_id=? AND r.question_id=q.id
--                        AND r.answer_mode IN (1,3))
--    ORDER BY q.sort_order, q.id LIMIT 1;
--    子查询现有索引 idx_user_question_time(user_id,question_id,created_at) 缺 subject_id
--    与 answer_mode，需要回表过滤；随该用户答题记录增长线性变慢。
--    qb_question 侧已有 idx_subject_status(subject_id,status) 与
--    idx_owner_subject_status_sort(subject_id,status,sort_order)，无需再补。
--
-- 2) QbUserWrongMapper.selectSmartCandidateQuestionId（mode=3 智能练习）
--    ORDER BY w.last_wrong_at, w.id LIMIT 1，
--    现有 idx_user_subject_status_time(user_id,subject_id,status,last_wrong_at) 已覆盖，无需补。
--
-- 幂等性：MySQL 9 不支持 CREATE INDEX IF NOT EXISTS。用 information_schema 判存 +
-- 动态 SQL 保证重复执行不报错；执行前请确认目标库没有同名索引被其他用途占用。

SET @idx_name := 'idx_user_subject_question_mode';
SET @tbl_name := 'qb_user_answer_record';
SET @db_name  := DATABASE();

SET @exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = @db_name
                  AND TABLE_NAME = @tbl_name
                  AND INDEX_NAME = @idx_name);

SET @ddl := IF(@exists = 0,
  'CREATE INDEX idx_user_subject_question_mode ON qb_user_answer_record (user_id, subject_id, question_id, answer_mode)',
  'SELECT ''idx_user_subject_question_mode 已存在，跳过'' AS msg');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 验收：EXPLAIN 断点 SQL 时，子查询的 key 应命中 idx_user_subject_question_mode，
-- Extra 出现 Using index（覆盖索引，不再回表）。
-- EXPLAIN SELECT q.id FROM qb_question q
-- WHERE q.subject_id=1 AND q.status=1
--   AND NOT EXISTS (SELECT 1 FROM qb_user_answer_record r
--                   WHERE r.user_id=10 AND r.subject_id=1 AND r.question_id=q.id
--                     AND r.answer_mode IN (1,3))
-- ORDER BY q.sort_order, q.id LIMIT 1;

-- ── 缓存运维速查 ──────────────────────────────────────────────────────────
-- 三模块连同一 Redis 实例的不同 database：AuthModule db0 / PracticeModule db1 /
-- UserModule db2 / AIModule db3；key 前缀统一 ez:v1:。
--   redis-cli -n 1 KEYS 'ez:v1:q:*' | wc -l     # 题目展示快照数量
--   redis-cli -n 1 --scan --pattern 'ez:v1:*'   # 用 SCAN 而非 KEYS 遍历生产
--   redis-cli -n 1 DEL 'ez:v1:q:123'            # 单题缓存手工失效
-- 缓存是加速器不是真相源：所有读路径在 Redis 故障时降级回源，清空缓存不会导致业务不可用，
-- 只会短暂把流量打回 MySQL。TTL 分四档：内容 30min / 元数据 10min / 动态 60s / 统计 90s。
-- 写路径失效集中在 PracticeModule 的 CacheInvalidator；UserModule / AIModule 各自在
-- 自己的写方法里失效，跨模块不互相 delete（连的不是同一个库）。
