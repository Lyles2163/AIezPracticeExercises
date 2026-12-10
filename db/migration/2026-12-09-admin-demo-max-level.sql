-- ============================================================================
-- 为用户 admin 生成高活跃度刷题演示数据，并达到最高成长等级（LV.10 · 登峰传奇）
-- 与最高金色工牌评级（SSR，成长值门槛 >= 2150）
--
-- 目标库：ezpracticeexercises（MySQL 8.0+）
-- 特点：
--   1. 动态读取 users_dev 中 username='admin' 的真实 id，以及现存已启用的
--      qb_question 与 oj_problem，不硬编码题目 ID；
--   2. 覆盖 2025~2026 跨年 400 天（含最近 35 天连续打卡不断档），每天题量与
--      单题用时呈自然波浪分布，让 GitHub 刷题数量/学习时长热力图色阶层次分明；
--   3. 同步聚合更新 qb_user_subject_stat、qb_user_wrong、qb_user_favorite、
--      oj_submission 与 user_profile_ext，全模块统计口径一致。
-- ============================================================================

USE ezpracticeexercises;

SET @admin_id := (SELECT id FROM users_dev WHERE username = 'admin' LIMIT 1);

-- 检查 admin 是否存在（若返回 NULL 请先确保 users_dev 里有 admin 账号）
SELECT @admin_id AS admin_user_id;

START TRANSACTION;

-- ----------------------------------------------------------------------------
-- （可选）如需重复执行并重置 admin 旧刷题统计，可取消下面 5 行注释
-- ----------------------------------------------------------------------------
-- DELETE FROM qb_user_answer_record WHERE user_id = @admin_id;
-- DELETE FROM qb_user_subject_stat  WHERE user_id = @admin_id;
-- DELETE FROM qb_user_wrong         WHERE user_id = @admin_id;
-- DELETE FROM qb_user_favorite      WHERE user_id = @admin_id;
-- DELETE FROM oj_submission         WHERE user_id = @admin_id;

-- ----------------------------------------------------------------------------
-- 1. 生成 ~1,000 条真实分布的逐题作答记录（qb_user_answer_record）
--    - 近 35 天每天均有作答（连续打卡 35 天）
--    - 近 400 天内约 180+ 个活跃日（覆盖 2025 与 2026 两年）
--    - 综合正确率约 89%，单题耗时 25s ~ 115s，总学习时长约 15~20 小时
-- ----------------------------------------------------------------------------
INSERT INTO qb_user_answer_record (
    user_id,
    subject_id,
    attempt_id,
    question_id,
    user_answer_json,
    is_correct,
    duration_ms,
    answer_mode,
    created_at
)
WITH RECURSIVE
days(day_offset) AS (
    SELECT 0
    UNION ALL
    SELECT day_offset + 1 FROM days WHERE day_offset < 400
),
active_days AS (
    SELECT
        day_offset,
        CASE
            -- 最近 35 天：保持高活跃连续打卡，每日 3 ~ 11 题
            WHEN day_offset <= 34 THEN 3 + ((day_offset * 5 + 3) MOD 9)
            -- 更早历史：约 45% 天数活跃，每日 1 ~ 13 题，形成自然 GitHub 色阶波峰波谷
            WHEN ((day_offset * 17 + 7) MOD 100) < 46 THEN 1 + ((day_offset * 11 + 2) MOD 13)
            ELSE 0
        END AS daily_quota
    FROM days
),
slots(slot_no) AS (
    SELECT 1
    UNION ALL
    SELECT slot_no + 1 FROM slots WHERE slot_no < 14
),
ranked_q AS (
    SELECT
        id AS question_id,
        subject_id,
        answer_json,
        ROW_NUMBER() OVER (ORDER BY id) AS rn,
        COUNT(*) OVER () AS q_total
    FROM qb_question
    WHERE status = 1
),
generated_rows AS (
    SELECT
        d.day_offset,
        s.slot_no,
        ((d.day_offset * 7 + s.slot_no * 3) MOD q.q_total) + 1 AS pick_rn,
        -- 约 89% 正确率
        CASE WHEN ((d.day_offset * 13 + s.slot_no * 7) MOD 9) = 0 THEN 0 ELSE 1 END AS is_correct,
        -- 单题耗时 25,000ms ~ 115,000ms（约 25 秒 ~ 1 分 55 秒）
        25000 + (((d.day_offset * 29 + s.slot_no * 43) MOD 91) * 1000) AS duration_ms,
        -- 混合 1(刷题) 与 3(智能练习)
        CASE WHEN (s.slot_no MOD 4) = 0 THEN 3 ELSE 1 END AS answer_mode,
        -- 分布在每天 08:15 ~ 22:28 之间，今天不超过当前时刻
        LEAST(
            NOW(),
            TIMESTAMP(
                DATE_SUB(CURDATE(), INTERVAL d.day_offset DAY),
                SEC_TO_TIME(29700 + (((d.day_offset * 19 + s.slot_no * 37) MOD 540) * 95))
            )
        ) AS created_at
    FROM active_days d
    JOIN slots s ON s.slot_no <= d.daily_quota
    CROSS JOIN (SELECT COUNT(*) AS q_total FROM qb_question WHERE status = 1) q
    WHERE @admin_id IS NOT NULL
      AND q.q_total > 0
)
SELECT
    @admin_id AS user_id,
    rq.subject_id,
    NULL AS attempt_id,
    rq.question_id,
    CASE
        WHEN g.is_correct = 1 THEN rq.answer_json
        ELSE CAST('"DEMO_WRONG"' AS JSON)
    END AS user_answer_json,
    g.is_correct,
    g.duration_ms,
    g.answer_mode,
    g.created_at
FROM generated_rows g
JOIN ranked_q rq ON rq.rn = g.pick_rn;

-- ----------------------------------------------------------------------------
-- 2. 按真实作答记录同步汇总各科目统计（qb_user_subject_stat）
-- ----------------------------------------------------------------------------
INSERT INTO qb_user_subject_stat (
    user_id,
    subject_id,
    total_count,
    correct_count,
    wrong_count,
    last_answer_at,
    created_at,
    updated_at
)
SELECT
    @admin_id AS user_id,
    r.subject_id,
    COUNT(*) AS total_count,
    SUM(CASE WHEN r.is_correct = 1 THEN 1 ELSE 0 END) AS correct_count,
    SUM(CASE WHEN r.is_correct = 0 THEN 1 ELSE 0 END) AS wrong_count,
    MAX(r.created_at) AS last_answer_at,
    MIN(r.created_at) AS created_at,
    NOW() AS updated_at
FROM qb_user_answer_record r
WHERE @admin_id IS NOT NULL
  AND r.user_id = @admin_id
  AND r.answer_mode IN (1, 3)
GROUP BY r.subject_id
ON DUPLICATE KEY UPDATE
    total_count    = VALUES(total_count),
    correct_count  = VALUES(correct_count),
    wrong_count    = VALUES(wrong_count),
    last_answer_at = VALUES(last_answer_at),
    updated_at     = NOW();

-- ----------------------------------------------------------------------------
-- 3. 同步错题本（qb_user_wrong）：大部分标记已攻克(status=2)，保留少量待攻克(status=1)
-- ----------------------------------------------------------------------------
INSERT INTO qb_user_wrong (
    user_id,
    subject_id,
    question_id,
    wrong_count,
    last_wrong_at,
    status,
    created_at,
    updated_at
)
WITH wrong_agg AS (
    SELECT
        subject_id,
        question_id,
        COUNT(*) AS wrong_cnt,
        MAX(created_at) AS last_wrong_at,
        MIN(created_at) AS first_wrong_at,
        ROW_NUMBER() OVER (ORDER BY MAX(created_at) DESC, question_id DESC) AS rn
    FROM qb_user_answer_record
    WHERE user_id = @admin_id
      AND is_correct = 0
    GROUP BY subject_id, question_id
)
SELECT
    @admin_id AS user_id,
    w.subject_id,
    w.question_id,
    w.wrong_cnt,
    w.last_wrong_at,
    CASE WHEN w.rn <= 3 THEN 1 ELSE 2 END AS status,
    w.first_wrong_at,
    NOW()
FROM wrong_agg w
WHERE @admin_id IS NOT NULL
ON DUPLICATE KEY UPDATE
    wrong_count   = VALUES(wrong_count),
    last_wrong_at = VALUES(last_wrong_at),
    status        = VALUES(status),
    updated_at    = NOW();

-- ----------------------------------------------------------------------------
-- 4. 添加重点收藏题（qb_user_favorite，最多取 10 道现存启用题）
-- ----------------------------------------------------------------------------
INSERT INTO qb_user_favorite (user_id, subject_id, question_id, created_at)
SELECT
    @admin_id,
    q.subject_id,
    q.id,
    DATE_SUB(NOW(), INTERVAL (q.id MOD 30) DAY)
FROM qb_question q
WHERE @admin_id IS NOT NULL
  AND q.status = 1
ORDER BY q.id ASC
LIMIT 10
ON DUPLICATE KEY UPDATE id = id;

-- ----------------------------------------------------------------------------
-- 5. 生成 OJ 编程提交与 AC 记录（oj_submission，覆盖现存所有启用 OJ 题）
-- ----------------------------------------------------------------------------
INSERT INTO oj_submission (
    user_id,
    problem_id,
    language,
    source_code,
    status,
    score,
    total,
    time_used_ms,
    memory_used_kb,
    error_msg,
    create_time,
    update_time
)
WITH RECURSIVE
oj_seq(n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM oj_seq WHERE n < 24
),
ranked_oj AS (
    SELECT
        id AS problem_id,
        ROW_NUMBER() OVER (ORDER BY id) AS rn,
        COUNT(*) OVER () AS oj_total
    FROM oj_problem
    WHERE status = 1
)
SELECT
    @admin_id AS user_id,
    p.problem_id,
    CASE (s.n MOD 3)
        WHEN 0 THEN 'java'
        WHEN 1 THEN 'python3'
        ELSE 'cpp'
    END AS language,
    '// EZ-Up SSR Demo AC Solution\n' AS source_code,
    CASE WHEN (s.n MOD 6) = 0 THEN 'WA' ELSE 'AC' END AS status,
    CASE WHEN (s.n MOD 6) = 0 THEN 3 ELSE 5 END AS score,
    5 AS total,
    18 + (s.n * 7 MOD 65) AS time_used_ms,
    1024 + (s.n * 128 MOD 4096) AS memory_used_kb,
    NULL AS error_msg,
    DATE_SUB(NOW(), INTERVAL (s.n * 3) DAY) AS create_time,
    DATE_SUB(NOW(), INTERVAL (s.n * 3) DAY) AS update_time
FROM oj_seq s
JOIN ranked_oj p ON p.rn = ((s.n - 1) MOD p.oj_total) + 1
WHERE @admin_id IS NOT NULL;

-- ----------------------------------------------------------------------------
-- 6. 同步完善 admin 个人资料扩展信息（保留已有头像不覆盖）
-- ----------------------------------------------------------------------------
INSERT INTO user_profile_ext (user_id, nickname, bio, school, major, updated_at)
SELECT
    @admin_id,
    'EZ-Up 首席架构师',
    '日拱一卒，功不唐捐 · LV.10 SSR 满级示范账号',
    '广东东软学院',
    '软件工程 · 全栈架构',
    NOW()
WHERE @admin_id IS NOT NULL
ON DUPLICATE KEY UPDATE
    nickname   = COALESCE(nickname, VALUES(nickname)),
    bio        = COALESCE(bio, VALUES(bio)),
    school     = COALESCE(school, VALUES(school)),
    major      = COALESCE(major, VALUES(major)),
    updated_at = NOW();

COMMIT;

-- ----------------------------------------------------------------------------
-- 7. 验证结果：确认 admin 的刷题总量、活跃天数、总时长与成长值（>= 2150 即 LV.10 + SSR）
-- ----------------------------------------------------------------------------
SELECT
    @admin_id AS admin_user_id,
    (SELECT COUNT(*) FROM qb_user_answer_record WHERE user_id = @admin_id) AS question_answers,
    (SELECT COUNT(*) FROM oj_submission WHERE user_id = @admin_id) AS oj_submits,
    (SELECT COUNT(DISTINCT problem_id) FROM oj_submission WHERE user_id = @admin_id AND status = 'AC') AS oj_ac_problems,
    (SELECT COUNT(DISTINCT DATE(created_at)) FROM qb_user_answer_record WHERE user_id = @admin_id) AS active_days,
    ROUND((SELECT COALESCE(SUM(LEAST(COALESCE(duration_ms, 45000), 600000)), 0) / 60000.0
           FROM qb_user_answer_record WHERE user_id = @admin_id), 1) AS total_study_minutes,
    (
        (SELECT COUNT(*) FROM qb_user_answer_record WHERE user_id = @admin_id) * 2
        + (SELECT COALESCE(SUM(CASE WHEN is_correct = 1 THEN 1 ELSE 0 END), 0) FROM qb_user_answer_record WHERE user_id = @admin_id)
        + (SELECT COUNT(*) FROM oj_submission WHERE user_id = @admin_id) * 2
        + (SELECT COALESCE(SUM(CASE WHEN status = 'AC' THEN 1 ELSE 0 END), 0) FROM oj_submission WHERE user_id = @admin_id)
        + FLOOR((SELECT COALESCE(SUM(LEAST(COALESCE(duration_ms, 45000), 600000)), 0) / 1000 FROM qb_user_answer_record WHERE user_id = @admin_id) / 120)
        + (SELECT COUNT(DISTINCT problem_id) FROM oj_submission WHERE user_id = @admin_id AND status = 'AC') * 15
        + 35 * 5
    ) AS estimated_growth_score;
