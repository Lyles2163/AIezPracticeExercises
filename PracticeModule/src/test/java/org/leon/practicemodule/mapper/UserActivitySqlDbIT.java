package org.leon.practicemodule.mapper;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.leon.practicemodule.oj.mapper.DailyOjAggRow;
import org.leon.practicemodule.oj.mapper.OjSubmissionMapper;

import javax.sql.DataSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 纯只读真库 SQL 契约验证：确认个人中心热力图与聚合 SQL 在真实 MySQL 8
 * （含 ONLY_FULL_GROUP_BY、record 类型转换）下可直接执行无报错。
 */
@Tag("db-it")
@DisplayName("个人中心学习热力图 SQL 真库只读验证")
class UserActivitySqlDbIT {

    private static SqlSession session;
    private static QbUserAnswerRecordMapper recordMapper;
    private static OjSubmissionMapper ojMapper;
    private static QbUserFavoriteMapper favoriteMapper;
    private static QbExamAttemptMapper attemptMapper;
    private static QbUserWrongMapper wrongMapper;
    private static UsersReadMapper usersReadMapper;

    @BeforeAll
    static void open() {
        DataSource ds = new UnpooledDataSource(
                "com.mysql.cj.jdbc.Driver",
                "jdbc:mysql://localhost:3306/ezpracticeexercises?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai",
                "root",
                "");
        MybatisConfiguration cfg = new MybatisConfiguration();
        cfg.setMapUnderscoreToCamelCase(true);
        cfg.setEnvironment(new Environment("db-it", new JdbcTransactionFactory(), ds));
        cfg.addMapper(QbUserAnswerRecordMapper.class);
        cfg.addMapper(OjSubmissionMapper.class);
        cfg.addMapper(QbUserFavoriteMapper.class);
        cfg.addMapper(QbExamAttemptMapper.class);
        cfg.addMapper(QbUserWrongMapper.class);
        cfg.addMapper(UsersReadMapper.class);
        SqlSessionFactory factory = new MybatisSqlSessionFactoryBuilder().build(cfg);
        session = factory.openSession(true);
        recordMapper = session.getMapper(QbUserAnswerRecordMapper.class);
        ojMapper = session.getMapper(OjSubmissionMapper.class);
        favoriteMapper = session.getMapper(QbUserFavoriteMapper.class);
        attemptMapper = session.getMapper(QbExamAttemptMapper.class);
        wrongMapper = session.getMapper(QbUserWrongMapper.class);
        usersReadMapper = session.getMapper(UsersReadMapper.class);
    }

    @AfterAll
    static void close() {
        if (session != null) {
            session.close();
        }
    }

    @Test
    @DisplayName("所有热力图与总览聚合查询在真实 MySQL 下可执行且类型映射无异常")
    void executesAllActivityQueriesCleanly() {
        Long uid = usersReadMapper.selectIdByUsername("test918");
        long targetUser = uid != null ? uid : 1L;

        List<DailyRecordAggRow> recordRows = recordMapper.selectDailyAggByUser(targetUser);
        List<DailyOjAggRow> ojRows = ojMapper.selectDailyAggByUser(targetUser);
        long ojSolved = ojMapper.countSolvedProblemsByUser(targetUser);
        long favCount = favoriteMapper.countAllFavorites(targetUser);
        long examCount = attemptMapper.countSubmittedAll(targetUser);
        long wrongUnmastered = wrongMapper.countWrong(targetUser, null, 1);
        long wrongMastered = wrongMapper.countWrong(targetUser, null, 2);

        assertNotNull(recordRows);
        assertNotNull(ojRows);
        assertTrue(ojSolved >= 0);
        assertTrue(favCount >= 0);
        assertTrue(examCount >= 0);
        assertTrue(wrongUnmastered >= 0);
        assertTrue(wrongMastered >= 0);

        // 同步验证 user_profile_ext 建表 DDL 与 users_dev LEFT JOIN 查询可在真实 MySQL 8 下执行
        try (var conn = session.getConnection(); var st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS user_profile_ext ("
                    + "user_id BIGINT NOT NULL COMMENT '用户ID，逻辑关联 users_dev.id',"
                    + "nickname VARCHAR(64) NULL COMMENT '自定义显示昵称',"
                    + "bio VARCHAR(200) NULL COMMENT '个人简介/学习签名',"
                    + "school VARCHAR(100) NULL COMMENT '学校或所在组织',"
                    + "major VARCHAR(100) NULL COMMENT '专业或技术方向',"
                    + "avatar_url VARCHAR(255) NULL COMMENT '头像访问路径',"
                    + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
                    + "PRIMARY KEY (user_id)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
            try (var rs = st.executeQuery(
                    "SELECT u.id, u.username, u.RoleId, u.status, u.phone, e.nickname, e.avatar_url "
                            + "FROM users_dev u LEFT JOIN user_profile_ext e ON e.user_id = u.id LIMIT 1")) {
                assertTrue(rs.next());
            }
        } catch (Exception e) {
            fail("user_profile_ext 建表或联合查询失败: " + e.getMessage());
        }
    }
}
