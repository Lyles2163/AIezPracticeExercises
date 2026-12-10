package org.leon.practicemodule.graph.service;

import org.leon.practicemodule.community.service.CommunityUserHelper;
import org.leon.practicemodule.graph.mapper.KgChapterMapper;
import org.leon.practicemodule.graph.mapper.KgCourseMapper;
import org.leon.practicemodule.graph.mapper.KgEdgeMapper;
import org.leon.practicemodule.graph.mapper.KgNodeMapper;
import org.leon.practicemodule.graph.pojo.KgChapter;
import org.leon.practicemodule.graph.pojo.KgCourse;
import org.leon.practicemodule.graph.pojo.KgEdge;
import org.leon.practicemodule.graph.pojo.KgNode;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识图谱内置课程初始化数据：
 * - 高等数学（6章，含函数与极限、导数与微分、中值定理、积分学、常微分方程、多元微积分）
 * - 数据结构与算法（3章，线性结构、树与图论、搜索与动态规划）
 * - Java 后端核心（3章，JVM与集合、并发编程、Spring与数据库）
 */
public final class KnowledgeGraphSeedData {

    private KnowledgeGraphSeedData() {
    }

    public record QuizSeed(String stem, List<String> options, String answer, String explanation) {
    }

    private record NodeSeed(
            int chapterNo,
            String key,
            String title,
            String nodeType,
            String importance,
            int difficulty,
            String summary,
            List<String> formulas,
            List<String> pitfalls,
            List<QuizSeed> quizzes
    ) {
    }

    private record EdgeSeed(String fromKey, String toKey, String relationType, String label) {
    }

    public static void seedAll(KgCourseMapper courseMapper,
                               KgChapterMapper chapterMapper,
                               KgNodeMapper nodeMapper,
                               KgEdgeMapper edgeMapper) {
        if (courseMapper.countAll() > 0) {
            return;
        }
        seedGaoshu(courseMapper, chapterMapper, nodeMapper, edgeMapper);
        seedDsAlgo(courseMapper, chapterMapper, nodeMapper, edgeMapper);
        seedJavaCore(courseMapper, chapterMapper, nodeMapper, edgeMapper);
    }

    private static void seedGaoshu(KgCourseMapper courseMapper,
                                   KgChapterMapper chapterMapper,
                                   KgNodeMapper nodeMapper,
                                   KgEdgeMapper edgeMapper) {
        Long cid = insertCourse(courseMapper, "gaoshu", "高等数学",
                "考研数学一/二/三核心知识全景图谱，从映射与极限一路通关多元微积分",
                "#22c55e", "数学", 1);

        insertChapter(chapterMapper, cid, 1, "函数与极限", "映射、数列极限、函数极限、无穷小与连续性");
        insertChapter(chapterMapper, cid, 2, "导数与微分", "导数定义、求导法则、隐函数与参数求导及高阶导数");
        insertChapter(chapterMapper, cid, 3, "微分中值定理与导数应用", "罗尔/拉格朗日/柯西定理、洛必达、泰勒与极值凹凸");
        insertChapter(chapterMapper, cid, 4, "一元函数积分学", "不定积分、换元分部、牛顿-莱布尼茨与反常积分");
        insertChapter(chapterMapper, cid, 5, "常微分方程", "一阶微分方程与二阶常系数线性微分方程");
        insertChapter(chapterMapper, cid, 6, "多元函数微积分", "偏导数、全微分、条件极值与二重积分");

        List<NodeSeed> nodes = List.of(
                // === 第 1 章 函数与极限（12 节点，4 层分支） ===
                new NodeSeed(1, "gs_map", "映射与函数", "概念", "CORE", 1,
                        "函数是数集到数集的特殊映射 y = f(x)，定义域与对应法则共同唯一确定一个函数。重点把握单调性、奇偶性、周期性与有界性。",
                        List.of("f: D → R,  ∀x ∈ D 存在唯一 y = f(x)", "偶函数: f(-x) = f(x)；奇函数: f(-x) = -f(x)", "反函数存在充分条件: 严格单调函数必有反函数"),
                        List.of("判断两函数是否相同，必须同时验证定义域与对应法则完全一致", "分段函数在分段点处的性质不能直接套用单侧公式"),
                        List.of(
                                q("下列哪一项是两函数完全相同的充要条件？", List.of("A. 表达式化简后一致", "B. 定义域与对应法则完全相同", "C. 值域相同", "D. 图像关于原点对称"), "B", "函数的三要素中，定义域和对应法则确定后值域随之唯一确定。"),
                                q("若 f(x) 为奇函数且在 x=0 处有定义，则 f(0) 必等于？", List.of("A. 1", "B. -1", "C. 0", "D. 不确定"), "C", "由 f(-0) = -f(0) 得 2f(0) = 0，故 f(0) = 0。")
                        )),
                new NodeSeed(1, "gs_elem", "基本初等函数与复合函数", "概念", "IMPORTANT", 1,
                        "幂、指、对、三角、反三角五类基本初等函数经过有限次四则运算与复合构成初等函数，复合函数需检验内层值域与外层定义域交集非空。",
                        List.of("复合函数: y = f(g(x)), 要求 g(D_g) ∩ D_f ≠ ∅", "ln(ab) = ln a + ln b,  a^x = e^{x ln a}"),
                        List.of("复合函数求定义域时，容易遗漏内层函数自身定义域限制"),
                        List.of(
                                q("复合函数 f(g(x)) 能够构成的前提是？", List.of("A. g(x) 的值域与 f(x) 的定义域交集非空", "B. g(x) 必须单调", "C. f(x) 必须连续", "D. 两者定义域相同"), "A", "只有当内层函数输出落在外层函数定义域内时，复合才有意义。")
                        )),
                new NodeSeed(1, "gs_seq", "数列极限与 ε-N 定义", "概念", "CORE", 2,
                        "当 n 无限增大时，数列 {x_n} 无限趋近于常数 A。数列极限具有唯一性、有界性与保号性，是整个微积分的基石。",
                        List.of("lim_{n→∞} x_n = A  ⇔  ∀ε>0, ∃N, 当 n>N 时 |x_n - A| < ε", "收敛数列必有界，但有界数列未必收敛（如 (-1)^n）"),
                        List.of("数列极限与前有限项无关，改变有限项不影响收敛性与极限值", "保号性中：由 x_n > 0 仅能推出 lim x_n ≥ 0（必须带等号！）"),
                        List.of(
                                q("若数列 {x_n} 收敛于 A，且对一切 n 有 x_n > 0，则一定有？", List.of("A. A > 0", "B. A ≥ 0", "C. A = 0", "D. A < 0"), "B", "极限保号性只保证弱不等号 A ≥ 0，例如 x_n = 1/n > 0 但极限为 0。"),
                                q("关于收敛数列与有界数列，正确的是？", List.of("A. 有界必收敛", "B. 收敛必有界", "C. 无界可能收敛", "D. 两者等价"), "B", "收敛数列必然有界，逆命题不成立。")
                        )),
                new NodeSeed(1, "gs_inf", "无穷小与无穷大", "概念", "CORE", 1,
                        "极限为零的变量称为无穷小。无穷小与有界函数的乘积仍是无穷小；在非零点处无穷小与无穷大互为倒数关系。",
                        List.of("lim f(x) = A  ⇔  f(x) = A + α(x), 其中 lim α(x) = 0", "有界函数 × 无穷小 = 无穷小（如 lim_{x→0} x·sin(1/x) = 0）"),
                        List.of("无穷小是变量而非很小的常数，唯一能作无穷小的常数是 0", "无限个无穷小之和未必是无穷小（如 n 个 1/n 相加为 1）"),
                        List.of(
                                q("lim_{x→0} x · sin(1/x) 的值为？", List.of("A. 1", "B. 不存在", "C. 0", "D. ∞"), "C", "x→0 是无穷小，sin(1/x) 有界（|sin(1/x)|≤1），二者乘积极限为 0。")
                        )),
                new NodeSeed(1, "gs_flim", "函数极限与左右极限", "定理", "CORE", 2,
                        "函数在点 x0 处极限存在的充要条件是左极限与右极限均存在且相等。分段函数分段点、含 |x|、e^{1/x}、arctan(1/x) 必分左右极限讨论。",
                        List.of("lim_{x→x0} f(x) = A  ⇔  f(x0-) = f(x0+) = A", "lim_{x→0+} e^{1/x} = +∞,  lim_{x→0-} e^{1/x} = 0"),
                        List.of("x→0 时 arctan(1/x) 左右极限分别为 +π/2 和 -π/2，极易漏分正负"),
                        List.of(
                                q("lim_{x→0} e^{1/x} 的结论是？", List.of("A. 0", "B. +∞", "C. 1", "D. 不存在"), "D", "右极限为 +∞，左极限为 0，左右极限不相等故极限不存在。")
                        )),
                new NodeSeed(1, "gs_alg", "极限四则运算法则", "运算", "IMPORTANT", 1,
                        "当两个极限各自存在时，其和差积商（分母极限非零）的极限等于极限的和差积商。拆项求极限必须先确认拆分后的部分均存在。",
                        List.of("lim [f(x) ± g(x)] = lim f(x) ± lim g(x)（前提：各自存在）", "存在 ± 不存在 = 不存在；非零常数 × 极限可先提出"),
                        List.of("绝对不能对 0/0 或 ∞-∞ 型直接拆成两个不存在的极限分别算"),
                        List.of(
                                q("若 lim f(x) 存在且 lim g(x) 不存在，则 lim [f(x) + g(x)] 一定？", List.of("A. 存在", "B. 不存在", "C. 为 0", "D. 不确定"), "B", "反证法：若和的极限存在，则 g = (f+g)-f 极限必存在，矛盾。")
                        )),
                new NodeSeed(1, "gs_imp2", "两个重要极限", "公式", "CORE", 2,
                        "处理 0/0 三角型与 1^∞ 幂指型极限的黄金武器。1^∞ 型直接套用标准三步曲：写成 e^{lim (u-1)v}。",
                        List.of("lim_{□→0} (sin □) / □ = 1", "lim_{□→0} (1 + □)^{1/□} = e", "1^∞ 型秒杀公式: lim u^v = exp(lim (u - 1)·v)"),
                        List.of("仅当 □→0 且满足 1^∞ 型时才能用公式，0^0 和 ∞^0 不可直接套用"),
                        List.of(
                                q("lim_{x→0} (1 + 2x)^{3/x} 等于？", List.of("A. e^2", "B. e^3", "C. e^6", "D. e^5"), "C", "属于 1^∞ 型，exp(lim 2x · 3/x) = e^6。")
                        )),
                new NodeSeed(1, "gs_eqinf", "等价无穷小替换", "方法", "CORE", 2,
                        "乘除因子中可用等价无穷小直接替换极大化简计算；加减项中仅在替换后首项系数不抵消时谨慎使用，否则应升阶用泰勒展开。",
                        List.of("x→0 时: sin x ~ tan x ~ arcsin x ~ arctan x ~ ln(1+x) ~ e^x - 1 ~ x", "1 - cos x ~ (1/2)x^2,  (1+x)^α - 1 ~ αx", "x - sin x ~ (1/6)x^3,  tan x - x ~ (1/3)x^3"),
                        List.of("加减法中盲目等价替换（如 tan x - sin x 若都换成 x 会错得 0）是考研头号失分点"),
                        List.of(
                                q("x→0 时，1 - cos(2x) 等价于？", List.of("A. x^2", "B. 2x^2", "C. 4x^2", "D. (1/2)x^2"), "B", "1 - cos u ~ (1/2)u^2 = (1/2)(2x)^2 = 2x^2。")
                        )),
                new NodeSeed(1, "gs_squeeze", "夹逼准则与单调有界准则", "定理", "CORE", 3,
                        "判断递推数列或 n 项和极限收敛的两大核心定理：放缩首尾同极限用夹逼；证明单调递增有上界（或递减有下界）用单调有界准则。",
                        List.of("若 y_n ≤ x_n ≤ z_n 且 lim y_n = lim z_n = A ⇒ lim x_n = A", "单调递增有上界 ⇔ 收敛；递推数列先证单调有界，再两边取极限解方程"),
                        List.of("用递推公式两边直接取极限前，必须先证明极限存在（单调有界），否则证明不完整"),
                        List.of(
                                q("求 n 项和极限（各项分母微小变化、同阶）通常优先使用？", List.of("A. 洛必达法则", "B. 夹逼准则或定积分定义", "C. 费马引理", "D. 柯西中值定理"), "B", "放缩出最大项与最小项的夹逼准则，或化为黎曼和转定积分，是最常见手段。")
                        )),
                new NodeSeed(1, "gs_infcmp", "无穷小的阶与主部", "性质", "IMPORTANT", 2,
                        "通过比值 lim α/β 刻画高阶无穷小 o(β)、同阶无穷小与等价无穷小。确定无穷小阶数 k 常配合泰勒公式展开到首个非零项。",
                        List.of("lim α/β = 0 ⇒ α = o(β)（高阶）", "lim α/β = C ≠ 0 ⇒ 同阶；C = 1 ⇒ 等价 α ~ β"),
                        List.of("变限积分的阶数规律：若 f(t) ~ a t^m，则 ∫_0^{g(x)} f(t)dt 的阶数为 (m+1)·deg(g)"),
                        List.of(
                                q("x→0 时，x - sin x 是 x 的几阶无穷小？", List.of("A. 1 阶", "B. 2 阶", "C. 3 阶", "D. 4 阶"), "C", "由泰勒展开 sin x = x - x^3/6 + o(x^3)，得 x - sin x ~ x^3/6，为 3 阶。")
                        )),
                new NodeSeed(1, "gs_cont", "函数连续性与间断点分类", "概念", "CORE", 2,
                        "连续即极限值等于函数值。间断点分第一类（可去、跳跃，左右极限皆存在）与第二类（无穷、振荡，至少一侧极限不存在）。",
                        List.of("连续定义: lim_{x→x0} f(x) = f(x0)", "第一类间断点: 左=右≠f(x0)为可去；左≠右为跳跃", "第二类间断点: 至少一侧为 ∞（无穷）或振荡"),
                        List.of("找间断点不仅要看分母为 0 的点，还要检查分段函数的分段点以及无定义点"),
                        List.of(
                                q("f(x) = (sin x)/x 在 x = 0 处属于哪类间断点？", List.of("A. 可去间断点", "B. 跳跃间断点", "C. 无穷间断点", "D. 振荡间断点"), "A", "x=0 无定义，但左右极限均存在且等于 1，故为可去间断点。")
                        )),
                new NodeSeed(1, "gs_closed", "闭区间连续函数性质", "定理", "IMPORTANT", 2,
                        "闭区间 [a, b] 上连续函数必具有有界性、最值定理、介值定理与零点定理，常用于存在性证明题的构造。",
                        List.of("零点定理: f(x) ∈ C[a,b] 且 f(a)·f(b) < 0 ⇒ ∃ξ ∈ (a,b) 使 f(ξ) = 0", "介值定理: 函数可取到最大值 M 与最小值 m 之间任意实数 μ"),
                        List.of("定理条件缺一不可：必须同时满足“闭区间”与“连续”"),
                        List.of(
                                q("利用零点定理证明方程在 (a,b) 内至少有一实根时，核心前提是？", List.of("A. f 在 (a,b) 可导", "B. f 在 [a,b] 连续且 f(a)f(b) < 0", "C. f 单调递增", "D. f'(a)f'(b) < 0"), "B", "闭区间连续且端点异号即可由零点定理保证存在根。")
                        )),

                // === 第 2 章 导数与微分（8 节点） ===
                new NodeSeed(2, "gs_deriv", "导数定义与几何意义", "概念", "CORE", 2,
                        "导数是函数增量与自变量增量之比的极限，几何上代表切线斜率。判断分段点或含绝对值点可导性必须回归左右导数定义。",
                        List.of("f'(x0) = lim_{h→0} [f(x0+h) - f(x0)] / h", "切线方程: y - f(x0) = f'(x0)(x - x0)"),
                        List.of("仅知 lim [f(x0+h)-f(x0-h)]/(2h) 存在不能推出 f'(x0) 存在（必须动点固定一端为 f(x0)）"),
                        List.of(
                                q("若 f(x) = |x|，则在 x = 0 处？", List.of("A. 连续且可导", "B. 连续但不可导", "C. 不连续", "D. 左右导数相等"), "B", "左导数 -1 ≠ 右导数 +1，故连续但不可导。")
                        )),
                new NodeSeed(2, "gs_d_cont", "可导与连续的关系", "性质", "IMPORTANT", 1,
                        "一点处可导必然连续，但连续未必可导（如尖点 |x| 或铅直切线 x^{1/3}）。",
                        List.of("可导 ⇒ 连续（逆命题不成立）", "不连续 ⇒ 必不可导"),
                        List.of("导函数本身未必连续，但导函数满足达布介值性且不存在第一类间断点"),
                        List.of(
                                q("函数在某点连续是其在该点可导的什么条件？", List.of("A. 充分不必要", "B. 必要不充分", "C. 充要条件", "D. 既不充分也不必要"), "B", "可导必连续，连续未必可导，故为必要不充分条件。")
                        )),
                new NodeSeed(2, "gs_rules", "四则求导法则", "运算", "CORE", 1,
                        "掌握基本求导公式及和差积商的求导法则，是所有微分计算的基本功。",
                        List.of("(uv)' = u'v + uv'", "(u/v)' = (u'v - uv') / v^2"),
                        List.of("商的求导分子中间是减号，且 u'v 在前，切勿颠倒"),
                        List.of(
                                q("若 y = x·e^x，则 y' 等于？", List.of("A. e^x", "B. (x+1)e^x", "C. x·e^x", "D. (x-1)e^x"), "B", "按乘法求导法则：1·e^x + x·e^x = (x+1)e^x。")
                        )),
                new NodeSeed(2, "gs_chain", "复合函数链式求导", "方法", "CORE", 2,
                        "复合函数求导由外向内逐层剥洋葱相乘，对抽象函数求导尤其需要注意对中间变量的识别。",
                        List.of("[f(g(x))]' = f'(g(x)) · g'(x)", "对数求导法: 幂指函数 u(x)^{v(x)} 先取 ln 再求导"),
                        List.of("抽象函数求二阶导 [f(g(x))]'' 时，必须同时对 f'(g(x)) 和 g'(x) 用乘法法则"),
                        List.of(
                                q("设 y = sin(x^2)，则 y' = ？", List.of("A. cos(x^2)", "B. 2x·cos(x^2)", "C. 2cos(x^2)", "D. x^2·cos(x^2)"), "B", "外层 sin 求导得 cos(x^2)，乘以内层 x^2 的导数 2x。")
                        )),
                new NodeSeed(2, "gs_imp_param", "隐函数与参数方程求导", "方法", "CORE", 2,
                        "隐函数方程两边直接对 x 求导（把 y 看成 y(x)）；参数方程一阶导为 y'(t)/x'(t)，二阶导切记再除以一次 x'(t)！",
                        List.of("参数一阶导: dy/dx = y'(t) / x'(t)", "参数二阶导: d^2y/dx^2 = [d(dy/dx)/dt] / x'(t)"),
                        List.of("求参数方程二阶导时漏除 x'(t) 是最高频的粗心扣分点"),
                        List.of(
                                q("参数方程 x=t^2, y=t^3 在 t=1 处的 dy/dx 为？", List.of("A. 1", "B. 3/2", "C. 2/3", "D. 3"), "B", "dy/dx = (3t^2)/(2t) = 3t/2，代入 t=1 得 3/2。")
                        )),
                new NodeSeed(2, "gs_high_d", "高阶导数与莱布尼茨公式", "公式", "IMPORTANT", 3,
                        "求 n 阶导数的三大法宝：直接归纳法、莱布尼茨公式（乘积项含多项式）、泰勒展开系数比对法。",
                        List.of("(uv)^{(n)} = Σ_{k=0}^n C(n,k) u^{(n-k)} v^{(k)}", "(sin x)^{(n)} = sin(x + nπ/2)"),
                        List.of("求某一点处的高阶导数 f^{(n)}(0)，优先用麦克劳林展开比对系数比直接求导快十倍"),
                        List.of(
                                q("设 f(x) = x^2 · e^x，则 f^{(10)}(0) 等于？", List.of("A. 10", "B. 45", "C. 90", "D. 100"), "C", "由莱布尼茨公式仅 k=2 项在 x=0 非零：C(10,2)·2·e^0 = 45×2 = 90。")
                        )),
                new NodeSeed(2, "gs_diff", "微分概念与一阶微分形式不变性", "概念", "IMPORTANT", 2,
                        "一元函数中可微与可导等价，dy = f'(x)dx 表示函数增量的线性主部，且无论 u 是自变量还是中间变量总有 dy = f'(u)du。",
                        List.of("Δy = A·Δx + o(Δx) ⇔ 可微，且 A = f'(x)", "dy = f'(x) dx"),
                        List.of("区分增量 Δy 与微分 dy：两者之差是 Δx 的高阶无穷小 o(Δx)"),
                        List.of(
                                q("一元函数在一点处可微与可导的关系是？", List.of("A. 可微强于可导", "B. 可导强于可微", "C. 充分必要等价", "D. 无关"), "C", "一元函数可微 ⇔ 可导；注意多元函数可微强于偏导存在！")
                        )),

                // === 第 3 章 微分中值定理与导数应用（7 节点） ===
                new NodeSeed(3, "gs_rolle", "费马引理与罗尔定理", "定理", "CORE", 2,
                        "极值点处可导必导数为零（费马引理）；闭区间连续、开区间可导且两端点相等，则区间内必有导数零点（罗尔定理）。",
                        List.of("罗尔定理: f ∈ C[a,b], 可导于(a,b), f(a)=f(b) ⇒ ∃ξ ∈ (a,b) 使 f'(ξ)=0"),
                        List.of("证明含 ξ 与 f'(ξ) 的等式，核心是逆向积分构造辅助函数 F(x) 使 F(a)=F(b)"),
                        List.of(
                                q("罗尔定理的三个前提条件不包括？", List.of("A. [a,b] 连续", "B. (a,b) 可导", "C. f(a)=f(b)", "D. f''(x) 存在"), "D", "罗尔定理只需一阶可导，不要求二阶导数存在。")
                        )),
                new NodeSeed(3, "gs_lagrange", "拉格朗日中值定理", "定理", "CORE", 3,
                        "连接函数增量与导数的桥梁，常用于不等式证明、导数界估计与单调性推导。",
                        List.of("f(b) - f(a) = f'(ξ)(b - a),  ξ ∈ (a, b)", "推论: 区间内 f'(x) ≡ 0 ⇔ f(x) 为常数"),
                        List.of("看到 f(b)-f(a) 或形如 arctan b - arctan a 的结构，第一时间联想到拉格朗日中值定理"),
                        List.of(
                                q("对 f(x) = ln x 在 [a,b] (0<a<b) 用拉格朗日中值定理可得 (b-a)/b < ln(b/a) < ？", List.of("A. (b-a)/a", "B. (b-a)/ab", "C. b/a", "D. a/b"), "A", "ln b - ln a = (b-a)/ξ，因 a<ξ<b 故 (b-a)/b < ln(b/a) < (b-a)/a。")
                        )),
                new NodeSeed(3, "gs_cauchy", "柯西中值定理", "定理", "IMPORTANT", 3,
                        "双函数形式的中值定理，是洛必达法则的理论基础，也是参数形式切线平行的几何表达。",
                        List.of("[f(b) - f(a)] / [g(b) - g(a)] = f'(ξ) / g'(ξ)  (要求 g'(x) ≠ 0)"),
                        List.of("同时出现两个函数比值且要求同一点 ξ 时，首选柯西中值定理"),
                        List.of(
                                q("柯西中值定理在 g(x) = x 时退化为哪一条定理？", List.of("A. 罗尔定理", "B. 拉格朗日中值定理", "C. 泰勒定理", "D. 零点定理"), "B", "代入 g(x)=x 得 [f(b)-f(a)]/(b-a) = f'(ξ)，即拉格朗日中值定理。")
                        )),
                new NodeSeed(3, "gs_lhopital", "洛必达法则", "方法", "CORE", 2,
                        "专治 0/0 与 ∞/∞ 型未定式极限，其余未定式（0·∞、∞-∞、1^∞、0^0、∞^0）需先恒等变形或取对数化归。",
                        List.of("lim f(x)/g(x) = lim f'(x)/g'(x)（前提：0/0 或 ∞/∞ 且右端极限存在或为∞）"),
                        List.of("若求导后极限震荡不存在（如 (x+sin x)/x），不能断言原极限不存在，应改用其他方法"),
                        List.of(
                                q("使用洛必达法则前最推荐先做什么来简化运算？", List.of("A. 直接连续求导五次", "B. 先化简非零因子与乘除等价无穷小", "C. 随意拆开加减项", "D. 忽略分母是否为 0"), "B", "先提非零常数因子并做乘除等价无穷小替换，可避免求导越求越复杂。")
                        )),
                new NodeSeed(3, "gs_taylor", "泰勒公式与麦克劳林展开", "公式", "CORE", 3,
                        "用多项式局部精准逼近光滑函数，佩亚诺余项用于求极限与高阶导，拉格朗日余项用于中值证明与不等式放缩。",
                        List.of("e^x = 1 + x + x^2/2! + x^3/3! + o(x^3)", "sin x = x - x^3/6 + o(x^3),  cos x = 1 - x^2/2 + x^4/24 + o(x^4)", "ln(1+x) = x - x^2/2 + x^3/3 + o(x^3)"),
                        List.of("加减型极限展开原则“上下同阶”：分母是 x^k，分子每一项都展开到 x^k"),
                        List.of(
                                q("e^x 在 x=0 处的 3 阶麦克劳林展开中 x^3 的系数为？", List.of("A. 1/2", "B. 1/3", "C. 1/6", "D. 1/24"), "C", "系数为 1/3! = 1/6。")
                        )),
                new NodeSeed(3, "gs_extrema", "单调性、极值与最值", "方法", "CORE", 2,
                        "一阶导符号决定单调性，驻点与不可导点共同构成极值嫌疑点；判断极值可用一阶导变号法或二阶导判别法。",
                        List.of("第一充分条件: f'(x) 过 x0 左正右负 ⇒ 极大值", "第二充分条件: f'(x0)=0 且 f''(x0)<0 ⇒ 极大值；f''(x0)>0 ⇒ 极小值"),
                        List.of("不可导点（如 |x| 在 x=0）也可能是极值点，切忌只找 f'(x)=0 的驻点"),
                        List.of(
                                q("若 f'(x0)=0 且 f''(x0) > 0，则 x0 是 f(x) 的？", List.of("A. 极大值点", "B. 极小值点", "C. 拐点", "D. 间断点"), "B", "由极值第二充分条件，二阶导大于零开口向上，故为极小值点。")
                        )),
                new NodeSeed(3, "gs_concave", "凹凸性、拐点与渐近线", "性质", "IMPORTANT", 2,
                        "二阶导大于零为凹（上凹），小于零为凸；拐点是曲线凹凸性改变的分界点。渐近线按铅直、水平、斜渐近线依次排查。",
                        List.of("f''(x) > 0 ⇒ 凹区间；f''(x) 过点变号 ⇒ 拐点 (x0, f(x0))", "斜渐近线 y=kx+b: k = lim f(x)/x, b = lim [f(x) - kx]"),
                        List.of("拐点是坐标点 (x0, f(x0))，不是单个横坐标；且 f''(x0)=0 未必是拐点（如 x^4）"),
                        List.of(
                                q("函数 y = x^4 在 x = 0 处是否为拐点？", List.of("A. 是拐点", "B. 不是拐点，是极小值点", "C. 既是极值点又是拐点", "D. 无定义"), "B", "y''=12x^2 ≥ 0 在两侧不变号，故不是拐点。")
                        )),

                // === 第 4 章 一元函数积分学（7 节点） ===
                new NodeSeed(4, "gs_indef", "原函数与不定积分", "概念", "CORE", 1,
                        "求导的逆运算：连续函数必有原函数，全体原函数 F(x)+C 构成不定积分。熟背基本积分表是积分计算的起跑线。",
                        List.of("∫ f(x) dx = F(x) + C  ⇔  F'(x) = f(x)", "∫ 1/(1+x^2) dx = arctan x + C,  ∫ 1/√(1-x^2) dx = arcsin x + C"),
                        List.of("不定积分结果千万别漏写任意常数 +C；含分母时记得 ln|x| 的绝对值"),
                        List.of(
                                q("不定积分 ∫ (1/x) dx 的标准结果是？", List.of("A. ln x + C", "B. ln|x| + C", "C. -1/x^2 + C", "D. e^x + C"), "B", "x 可正可负，必须加绝对值 ln|x| + C。")
                        )),
                new NodeSeed(4, "gs_subst", "换元积分法", "方法", "CORE", 2,
                        "第一类换元（凑微分）通过识别导数配对化繁为简；第二类换元常用三角代换消除 √(a^2-x^2)、√(a^2+x^2) 等根式。",
                        List.of("凑微分: ∫ f(φ(x))φ'(x)dx = ∫ f(u)du", "三角代换: √(a^2-x^2) 令 x=a sin t；√(a^2+x^2) 令 x=a tan t"),
                        List.of("不定积分换元算出结果后必须回代原变量 x；定积分换元务必同步换上下限"),
                        List.of(
                                q("计算 ∫ √(1 - x^2) dx 最常用的第二类换元是？", List.of("A. x = tan t", "B. x = sin t", "C. x = sec t", "D. x = e^t"), "B", "令 x = sin t 可将 √(1-x^2) 化为 cos t。")
                        )),
                new NodeSeed(4, "gs_parts", "分部积分法", "方法", "CORE", 2,
                        "乘积求导的逆法则，选 u 遵循“反对幂指三”（反三角、对数、幂函数、指数、三角依次优先作为 u，其余凑入 dv）。",
                        List.of("∫ u dv = uv - ∫ v du", "表格法可一键速算 多项式 × e^{ax}/sin(ax)/cos(ax)"),
                        List.of("e^x·sin x 型连续分部两次后会回到原积分，移项合并解出即可"),
                        List.of(
                                q("计算 ∫ x·ln x dx 时，按照“反对幂指三”应将谁选作 u？", List.of("A. x", "B. ln x", "C. x·ln x", "D. 1"), "B", "对数函数优先级高于幂函数，令 u = ln x, dv = x dx。")
                        )),
                new NodeSeed(4, "gs_defint", "定积分概念与对称性质", "性质", "CORE", 2,
                        "定积分是黎曼和的极限，代表曲边梯形有向面积。善用对称区间奇偶性（奇零偶倍）与华里士点火公式能瞬间提速。",
                        List.of("对称区间 [-a, a]: 奇函数积分为 0，偶函数为 2∫_0^a f(x)dx", "区间再现公式: ∫_a^b f(x)dx = ∫_a^b f(a+b-x)dx"),
                        List.of("定积分结果是一个与积分变量字母无关的实数"),
                        List.of(
                                q("定积分 ∫_{-1}^{1} (x^3 + cos x) dx 等于？", List.of("A. 0", "B. 2 sin 1", "C. sin 1", "D. 2 cos 1"), "B", "x^3 为奇函数积分为 0，cos x 为偶函数积分为 2∫_0^1 cos x dx = 2 sin 1。")
                        )),
                new NodeSeed(4, "gs_nl", "牛顿-莱布尼茨公式", "公式", "CORE", 1,
                        "沟通微分学与积分学的基本定理：只要找到被积函数的任一原函数 F(x)，定积分就等于 F(b) - F(a)。",
                        List.of("∫_a^b f(x) dx = F(b) - F(a)"),
                        List.of("使用前需确认被积函数在区间上连续（无瑕点），否则误用会导致严重错误（如 ∫_{-1}^1 1/x^2 dx）"),
                        List.of(
                                q("∫_0^1 e^x dx 的值是？", List.of("A. e", "B. e - 1", "C. e + 1", "D. 1"), "B", "F(1)-F(0) = e^1 - e^0 = e - 1。")
                        )),
                new NodeSeed(4, "gs_varint", "变限积分求导", "公式", "CORE", 3,
                        "变上限积分是考研压轴常客，常与洛必达法则、中值定理和微分方程联合命题。",
                        List.of("d/dx [∫_{φ(x)}^{ψ(x)} f(t) dt] = f(ψ(x))ψ'(x) - f(φ(x))φ'(x)"),
                        List.of("若被积函数里同时含 x 和 t（如 f(x-t)），必须先做变量代换 u = x-t 把 x 移出被积函数再求导"),
                        List.of(
                                q("设 F(x) = ∫_0^{x^2} cos t dt，则 F'(x) = ？", List.of("A. cos(x^2)", "B. 2x·cos(x^2)", "C. sin(x^2)", "D. 2x·sin(x^2)"), "B", "代入上限并乘以上限导数 2x，得 2x·cos(x^2)。")
                        )),
                new NodeSeed(4, "gs_improper", "反常积分敛散性", "定理", "IMPORTANT", 3,
                        "分为无穷区间反常积分与无界函数瑕积分。牢记两个黄金 p-积分基准，结合等价比较审敛法快速判断。",
                        List.of("∫_1^{+∞} 1/x^p dx: p > 1 收敛，p ≤ 1 发散", "∫_0^1 1/x^p dx: p < 1 收敛，p ≥ 1 发散"),
                        List.of("无穷远与零点附近 p-积分的收敛方向正好相反，切勿记混！"),
                        List.of(
                                q("反常积分 ∫_1^{+∞} (1 / x^2) dx 的敛散性及结果为？", List.of("A. 发散", "B. 收敛于 1", "C. 收敛于 1/2", "D. 收敛于 2"), "B", "p=2>1 收敛，[-1/x]_1^{+∞} = 0 - (-1) = 1。")
                        )),

                // === 第 5 章 常微分方程（5 节点） ===
                new NodeSeed(5, "gs_ode_base", "微分方程基本概念", "概念", "NORMAL", 1,
                        "含未知函数及其导数的方程称为微分方程；最高阶导数的阶数即方程阶数，含与阶数相等个独立任意常数的解为通解。",
                        List.of("阶数 = 方程中出现的最高阶导数阶数", "初值条件确定通解中的任意常数 C 得特解"),
                        List.of("齐次方程有两种含义：y'=φ(y/x) 称一阶齐次，线性方程右端为 0 称线性齐次"),
                        List.of(
                                q("微分方程 y'' + 3y' + 2y = 0 的通解中应包含几个独立任意常数？", List.of("A. 1 个", "B. 2 个", "C. 3 个", "D. 0 个"), "B", "二阶微分方程通解包含 2 个独立任意常数。")
                        )),
                new NodeSeed(5, "gs_ode_sep", "可分离变量与齐次方程", "方法", "CORE", 2,
                        "形如 dy/dx = f(x)g(y) 直接分离变量两边积分；齐次方程 y' = φ(y/x) 令 u = y/x 即可化为可分离变量方程。",
                        List.of("dy/g(y) = f(x)dx ⇒ ∫ dy/g(y) = ∫ f(x)dx + C", "齐次代换: y = u·x,  dy/dx = u + x·du/dx"),
                        List.of("分离变量除以 g(y) 时别忘了检查 g(y)=0 是否为遗漏的特解"),
                        List.of(
                                q("求解一阶齐次方程 dy/dx = (x+y)/x 的标准变量代换是？", List.of("A. u = x+y", "B. u = y/x", "C. u = xy", "D. u = x^2"), "B", "化为 dy/dx = 1 + y/x 后令 u = y/x。")
                        )),
                new NodeSeed(5, "gs_ode_lin1", "一阶线性微分方程", "公式", "CORE", 2,
                        "标准型 y' + P(x)y = Q(x)，直接套用常数变易法导出的通解公式，必要时把 x 看作 y 的函数（反看）可化非线性为线性。",
                        List.of("通解公式: y = e^{-∫Pdx} · [∫ Q(x)·e^{∫Pdx} dx + C]"),
                        List.of("公式里两个积分号前的正负号一负一正，且 ∫Pdx 无需再写常数 C"),
                        List.of(
                                q("若方程关于 y 非线性但关于 x 满足 dx/dy + P(y)x = Q(y)，应如何处理？", List.of("A. 无法求解", "B. 把 x 视为 y 的函数直接套一阶线性公式", "C. 两边求二次导", "D. 令 y=0"), "B", "互换自变量与因变量角色是一阶方程高频技巧。")
                        )),
                new NodeSeed(5, "gs_ode_lin2h", "二阶常系数齐次线性方程", "公式", "CORE", 2,
                        "写出特征方程 r^2 + pr + q = 0，根据判别式 Δ>0（两实根）、Δ=0（重实根）、Δ<0（共轭复根）直接写出通解。",
                        List.of("两不同实根 r1, r2: y = C1 e^{r1 x} + C2 e^{r2 x}", "重根 r: y = (C1 + C2 x) e^{rx}", "复根 α ± βi: y = e^{αx}(C1 cos βx + C2 sin βx)"),
                        List.of("复根通解中 e^{αx} 的系数是实部 α，三角函数角频率是虚部 β"),
                        List.of(
                                q("方程 y'' - 4y' + 4y = 0 的通解是？", List.of("A. C1 e^{2x} + C2 e^{-2x}", "B. (C1 + C2 x)e^{2x}", "C. e^{2x}(C1 cos x + C2 sin x)", "D. C1 + C2 x"), "B", "特征方程 (r-2)^2 = 0 有二重根 r=2，通解为 (C1 + C2 x)e^{2x}。")
                        )),
                new NodeSeed(5, "gs_ode_lin2nh", "二阶常系数非齐次特解", "方法", "IMPORTANT", 3,
                        "通解 = 齐次通解 + 非齐次特解；用待定系数法设特解 y* 时，切记根据特征根重数 k 乘以修正因子 x^k！",
                        List.of("f(x) = P_m(x)e^{λx} ⇒ 设 y* = x^k Q_m(x)e^{λx}", "k = 0(λ非特征根), 1(单特征根), 2(重特征根)"),
                        List.of("忘记乘以 x^k 修正项会导致代入后左端消零解不出系数"),
                        List.of(
                                q("方程 y'' - y = e^x 的特解 y* 应设为？", List.of("A. A e^x", "B. A x e^x", "C. A x^2 e^x", "D. (Ax+B)e^x"), "B", "λ=1 是特征方程 r^2-1=0 的单根，故 k=1，设 y* = A x e^x。")
                        )),

                // === 第 6 章 多元函数微积分（6 节点） ===
                new NodeSeed(6, "gs_multi_lim", "多元函数极限与连续", "概念", "IMPORTANT", 2,
                        "二重极限要求点 (x,y) 沿任意路径趋近 (x0,y0) 时极限都相同；证明不存在常取直线 y=kx 或抛物线 y=kx^2 找到不同极限。",
                        List.of("不同路径极限不等 ⇒ 二重极限不存在", "极坐标法: 令 x=r cos θ, y=r sin θ，若 r→0 极限与 θ 无关则存在"),
                        List.of("仅沿所有直线 y=kx 极限相同仍不足以证明二重极限存在（可能沿抛物线不同）"),
                        List.of(
                                q("证明二元函数极限 lim_{(x,y)→(0,0)} (xy)/(x^2+y^2) 不存在最快捷的方法是？", List.of("A. 洛必达法则", "B. 取路径 y=kx 得到结果依赖 k", "C. 泰勒展开", "D. 分部积分"), "B", "沿 y=kx 代入得 k/(1+k^2)，随 k 变化故极限不存在。")
                        )),
                new NodeSeed(6, "gs_partial", "偏导数与全微分", "概念", "CORE", 2,
                        "求偏导时将其他变量看作常数；全微分 dz = f_x dx + f_y dy 要求可微，注意偏导存在推不出连续，但偏导连续必可微！",
                        List.of("dz = (∂z/∂x) dx + (∂z/∂y) dy", "充分条件: 偏导数连续 ⇒ 可微 ⇒ 连续且偏导存在"),
                        List.of("多元函数中“偏导存在”与“连续”互不蕴含，这是最经典概念辨析题"),
                        List.of(
                                q("二元函数在某点偏导数连续，则它在该点一定？", List.of("A. 可微且连续", "B. 不可微", "C. 不连续", "D. 偏导为零"), "A", "一阶偏导连续是可微的充分条件，可微必连续。")
                        )),
                new NodeSeed(6, "gs_mchain", "多元复合与隐函数求导", "方法", "CORE", 3,
                        "画树状变量依赖图：连线相乘、分叉相加！隐函数 F(x,y,z)=0 偏导公式带负号：∂z/∂x = -F_x / F_z。",
                        List.of("∂z/∂x = - F_x / F_z,  ∂z/∂y = - F_y / F_z"),
                        List.of("求多元复合二阶偏导时，f_1' 仍是复合函数，再次求导别漏掉链式展开"),
                        List.of(
                                q("由方程 F(x,y,z)=0 确定的隐函数 z=z(x,y)，公式 ∂z/∂x 等于？", List.of("A. F_x / F_z", "B. -F_x / F_z", "C. -F_z / F_x", "D. F_y / F_z"), "B", "隐函数求导公式切勿漏掉负号。")
                        )),
                new NodeSeed(6, "gs_mext", "多元极值与拉格朗日乘数法", "方法", "CORE", 3,
                        "无条件极值用 AC - B^2 判别法（A=f_xx, B=f_xy, C=f_yy）；条件极值构造拉格朗日函数 L = f + λφ 并令各偏导为零。",
                        List.of("AC - B^2 > 0: A<0 极大，A>0 极小；AC - B^2 < 0 非极值", "L(x,y,λ) = f(x,y) + λ φ(x,y)"),
                        List.of("AC - B^2 = 0 时判别法失效，需回归定义直接考察函数增量符号"),
                        List.of(
                                q("二元函数驻点处满足 A=f_xx=2, B=f_xy=1, C=f_yy=3，则该点是？", List.of("A. 极大值点", "B. 极小值点", "C. 非极值点", "D. 无法判定"), "B", "AC-B^2 = 6-1 = 5 > 0 且 A=2 > 0，故为极小值点。")
                        )),
                new NodeSeed(6, "gs_dint", "二重积分直角坐标计算", "运算", "CORE", 2,
                        "化二重积分为先 y 后 x（X 型区域）或先 x 后 y（Y 型区域）的累次积分，遇难积函数优先尝试交换积分次序！",
                        List.of("∬_D f(x,y) dσ = ∫_a^b dx ∫_{φ1(x)}^{φ2(x)} f(x,y) dy", "区域关于 y 轴对称且被积函数关于 x 为奇函数 ⇒ 积分为 0"),
                        List.of("交换积分次序必须先画出积分区域 D 的草图再重新确定上下限"),
                        List.of(
                                q("遇到 ∫_0^1 dx ∫_x^1 e^{y^2} dy 这种内层无初等原函数的积分应如何处理？", List.of("A. 强行分部积分", "B. 画图交换积分次序改为先对 x 积分", "C. 结果必为 0", "D. 换用拉格朗日法"), "B", "交换次序后内层对 x 积分产生因子 y，即可凑微分求出。")
                        )),
                new NodeSeed(6, "gs_polar", "二重积分极坐标变换", "方法", "CORE", 2,
                        "区域为圆、扇形、圆环或被积函数含 x^2+y^2 时果断切极坐标，面积元素 dσ = r dr dθ 千万别漏乘雅可比因子 r！",
                        List.of("x = r cos θ,  y = r sin θ,  x^2 + y^2 = r^2", "∬_D f(x,y) dσ = ∫_α^β dθ ∫_{r1(θ)}^{r2(θ)} f(r cos θ, r sin θ) · r dr"),
                        List.of("极坐标积分漏乘额外因子 r 是二重积分最常见的失误"),
                        List.of(
                                q("二重积分化为极坐标时，面积元素 dxdy 等于？", List.of("A. dr dθ", "B. r dr dθ", "C. r^2 dr dθ", "D. (1/r) dr dθ"), "B", "极坐标变换的雅可比行列式为 r，故 dxdy = r dr dθ。")
                        ))
        );

        Map<String, Long> idMap = insertNodes(nodeMapper, cid, nodes);

        List<EdgeSeed> edges = List.of(
                // Ch1 树状层级 + 关联
                new EdgeSeed("gs_map", "gs_elem", "PREREQUISITE", "复合扩展"),
                new EdgeSeed("gs_elem", "gs_flim", "PREREQUISITE", "趋近分析"),
                new EdgeSeed("gs_seq", "gs_flim", "PREREQUISITE", "归结原则"),
                new EdgeSeed("gs_seq", "gs_squeeze", "PREREQUISITE", "收敛判别"),
                new EdgeSeed("gs_inf", "gs_infcmp", "PREREQUISITE", "阶数刻画"),
                new EdgeSeed("gs_inf", "gs_eqinf", "PREREQUISITE", "等价替换"),
                new EdgeSeed("gs_flim", "gs_alg", "PREREQUISITE", "极限运算"),
                new EdgeSeed("gs_alg", "gs_imp2", "PREREQUISITE", "典型极限"),
                new EdgeSeed("gs_imp2", "gs_eqinf", "PREREQUISITE", "公式推导"),
                new EdgeSeed("gs_infcmp", "gs_eqinf", "RELATED", "主部等价"),
                new EdgeSeed("gs_flim", "gs_cont", "PREREQUISITE", "连续定义"),
                new EdgeSeed("gs_cont", "gs_closed", "PREREQUISITE", "闭区间性质"),
                // Ch2
                new EdgeSeed("gs_flim", "gs_deriv", "PREREQUISITE", "差商极限"),
                new EdgeSeed("gs_cont", "gs_d_cont", "PREREQUISITE", "连续对比"),
                new EdgeSeed("gs_deriv", "gs_d_cont", "PREREQUISITE", "可导推出"),
                new EdgeSeed("gs_deriv", "gs_rules", "PREREQUISITE", "运算推导"),
                new EdgeSeed("gs_rules", "gs_chain", "PREREQUISITE", "复合法则"),
                new EdgeSeed("gs_chain", "gs_imp_param", "PREREQUISITE", "隐式/参数"),
                new EdgeSeed("gs_rules", "gs_high_d", "PREREQUISITE", "逐阶求导"),
                new EdgeSeed("gs_deriv", "gs_diff", "PREREQUISITE", "线性主部"),
                // Ch3
                new EdgeSeed("gs_closed", "gs_rolle", "PREREQUISITE", "最值推出"),
                new EdgeSeed("gs_deriv", "gs_rolle", "PREREQUISITE", "费马引理"),
                new EdgeSeed("gs_rolle", "gs_lagrange", "PREREQUISITE", "辅助构造"),
                new EdgeSeed("gs_lagrange", "gs_cauchy", "PREREQUISITE", "双函数推广"),
                new EdgeSeed("gs_cauchy", "gs_lhopital", "PREREQUISITE", "未定式推导"),
                new EdgeSeed("gs_high_d", "gs_taylor", "PREREQUISITE", "多项式逼近"),
                new EdgeSeed("gs_eqinf", "gs_taylor", "RELATED", "高阶替换"),
                new EdgeSeed("gs_lagrange", "gs_extrema", "PREREQUISITE", "单调判别"),
                new EdgeSeed("gs_extrema", "gs_concave", "PREREQUISITE", "二阶形态"),
                // Ch4
                new EdgeSeed("gs_rules", "gs_indef", "PREREQUISITE", "求导逆运算"),
                new EdgeSeed("gs_indef", "gs_subst", "PREREQUISITE", "凑微分"),
                new EdgeSeed("gs_diff", "gs_subst", "RELATED", "微分不变性"),
                new EdgeSeed("gs_indef", "gs_parts", "PREREQUISITE", "乘积逆法则"),
                new EdgeSeed("gs_subst", "gs_nl", "PREREQUISITE", "原函数计算"),
                new EdgeSeed("gs_defint", "gs_nl", "PREREQUISITE", "基本定理"),
                new EdgeSeed("gs_nl", "gs_varint", "PREREQUISITE", "变上限求导"),
                new EdgeSeed("gs_nl", "gs_improper", "PREREQUISITE", "极限推广"),
                // Ch5
                new EdgeSeed("gs_indef", "gs_ode_base", "PREREQUISITE", "积分还原"),
                new EdgeSeed("gs_ode_base", "gs_ode_sep", "PREREQUISITE", "分离求解"),
                new EdgeSeed("gs_ode_sep", "gs_ode_lin1", "PREREQUISITE", "常数变易"),
                new EdgeSeed("gs_ode_lin1", "gs_ode_lin2h", "PREREQUISITE", "高阶线性"),
                new EdgeSeed("gs_ode_lin2h", "gs_ode_lin2nh", "PREREQUISITE", "特解叠加"),
                // Ch6
                new EdgeSeed("gs_flim", "gs_multi_lim", "PREREQUISITE", "高维推广"),
                new EdgeSeed("gs_multi_lim", "gs_partial", "PREREQUISITE", "偏导全微"),
                new EdgeSeed("gs_diff", "gs_partial", "RELATED", "全微分对比"),
                new EdgeSeed("gs_partial", "gs_mchain", "PREREQUISITE", "链式法则"),
                new EdgeSeed("gs_partial", "gs_mext", "PREREQUISITE", "多元极值"),
                new EdgeSeed("gs_nl", "gs_dint", "PREREQUISITE", "累次积分"),
                new EdgeSeed("gs_dint", "gs_polar", "PREREQUISITE", "极坐标变换")
        );
        insertEdges(edgeMapper, cid, idMap, edges);
    }

    private static void seedDsAlgo(KgCourseMapper courseMapper,
                                   KgChapterMapper chapterMapper,
                                   KgNodeMapper nodeMapper,
                                   KgEdgeMapper edgeMapper) {
        Long cid = insertCourse(courseMapper, "ds_algo", "数据结构与算法",
                "408 考研与技术面试必考算法脉络：线性结构、树图与动态规划",
                "#6366f1", "算法", 2);

        insertChapter(chapterMapper, cid, 1, "线性结构与复杂度", "复杂度分析、链表、栈队列、双指针与单调结构");
        insertChapter(chapterMapper, cid, 2, "树、堆与图论", "二叉树、BST/平衡树、堆、图遍历与最短路径");
        insertChapter(chapterMapper, cid, 3, "搜索、贪心与动态规划", "二分答案、回溯剪枝、贪心证明与背包/区间 DP");

        List<NodeSeed> nodes = List.of(
                new NodeSeed(1, "ds_big_o", "时间与空间复杂度", "概念", "CORE", 1,
                        "用大 O 记号衡量输入规模 n 增长时算法运行时间与辅助空间的渐进上界，递归复杂度可用主定理快速推导。",
                        List.of("O(1) < O(log n) < O(n) < O(n log n) < O(n^2) < O(2^n)", "主定理: T(n) = aT(n/b) + f(n)"),
                        List.of("递归算法的栈帧深度也计入空间复杂度，不可忽略"),
                        List.of(q("归并排序的时间复杂度和空间复杂度分别是？", List.of("A. O(n log n), O(1)", "B. O(n log n), O(n)", "C. O(n^2), O(1)", "D. O(n), O(n)"), "B", "归并排序需要 O(n) 临时数组完成合并。"))),
                new NodeSeed(1, "ds_list", "数组与链表", "概念", "CORE", 1,
                        "数组连续存储支持 O(1) 随机访问；链表节点分散支持 O(1) 指针插删。虚拟头节点 dummy 能大幅减少链表边界特判。",
                        List.of("数组随机访问 O(1)，头插 O(n)；链表定位 O(n)，已知前驱插删 O(1)"),
                        List.of("链表反转与合并时务必先保存 next 指针再修改指向，防止断链"),
                        List.of(q("判断单链表是否有环且空间复杂度 O(1) 的经典算法是？", List.of("A. 哈希表", "B. 快慢双指针", "C. 递归遍历", "D. 归并排序"), "B", "快指针每次走两步、慢指针走一步，有环必相遇。"))),
                new NodeSeed(1, "ds_stack", "栈与队列", "概念", "IMPORTANT", 1,
                        "栈后进先出（LIFO）适配括号匹配与表达式求值；队列先进先出（FIFO）驱动层序遍历与 BFS。",
                        List.of("循环队列判满: (rear + 1) % cap == front"),
                        List.of("双栈模拟队列均摊时间复杂度为 O(1)，而非每次都倒腾"),
                        List.of(q("若进栈序列为 1,2,3，以下哪个不可能是出栈序列？", List.of("A. 3,2,1", "B. 2,1,3", "C. 3,1,2", "D. 1,3,2"), "C", "3 最先出栈说明 1 和 2 已在栈中，只能先出 2 再出 1。"))),
                new NodeSeed(1, "ds_twoptr", "双指针与滑动窗口", "方法", "CORE", 2,
                        "利用单调性维护区间 [left, right]：右指针扩张纳新、左指针按条件收缩，将 O(n^2) 暴力子数组问题降至 O(n)。",
                        List.of("while (right < n) { 扩右窗; while (满足收缩条件) 缩左窗; 更新答案; }"),
                        List.of("存在负数元素时子数组和不再单调，不能直接用滑动窗口，应改用前缀和+哈希表"),
                        List.of(q("无重复字符的最长子串最优时间复杂度是？", List.of("A. O(n^2)", "B. O(n log n)", "C. O(n)", "D. O(1)"), "C", "左右指针各最多遍历数组一次，配合哈希表总复杂度 O(n)。"))),
                new NodeSeed(1, "ds_mono", "单调栈与单调队列", "方法", "IMPORTANT", 3,
                        "单调栈 O(n) 解决每个元素的“下一个更大/更小元素”；单调队列 O(n) 解决固定宽度滑动窗口最值。",
                        List.of("找右侧首个更大元素 ⇒ 维护栈底到栈顶单调递减栈"),
                        List.of("栈中通常存元素下标而非数值，便于同时计算距离与宽度（如接雨水/柱状图最大矩形）"),
                        List.of(q("求解滑动窗口最大值问题的最优数据结构是？", List.of("A. 单调双端队列", "B. 普通队列", "C. 链表", "D. 邻接矩阵"), "A", "单调双端队列队头始终保持当前窗口最大值，总时间 O(n)。"))),

                new NodeSeed(2, "ds_tree", "二叉树遍历与递归", "概念", "CORE", 2,
                        "掌握前中后序递归与迭代遍历、层序 BFS 遍历；由“中序 + 前序（或后序）”可唯一还原二叉树。",
                        List.of("二叉树节点数 n = n0 + n1 + n2 且 n0 = n2 + 1"),
                        List.of("仅靠前序和后序无法唯一确定一棵二叉树（单孩子左右无法区分）"),
                        List.of(q("一棵非空二叉树有 10 个度为 2 的节点，则叶子节点数为？", List.of("A. 9", "B. 10", "C. 11", "D. 12"), "C", "由性质 n0 = n2 + 1 得 11。"))),
                new NodeSeed(2, "ds_bst", "二叉搜索树与平衡树", "概念", "IMPORTANT", 2,
                        "BST 中序遍历严格递增；为防退化成链引入 AVL 旋转与红黑树五条性质，保证查插删稳定 O(log n)。",
                        List.of("BST: 左子树全 < 根 < 右子树", "AVL 平衡因子 |h_L - h_R| ≤ 1"),
                        List.of("校验合法 BST 不能只比较父子节点，必须传递上下界 (min, max)"),
                        List.of(q("二叉搜索树的中序遍历结果一定满足？", List.of("A. 降序", "B. 严格升序", "C. 层次有序", "D. 随机顺序"), "B", "左<根<右决定了中序输出升序。"))),
                new NodeSeed(2, "ds_heap", "堆与优先队列", "概念", "CORE", 2,
                        "完全二叉树数组存储，大顶堆/小顶堆支持 O(log n) 插入弹出与 O(1) 取最值，常用于 Top-K 与中位数流。",
                        List.of("父节点 i，左子 2i+1，右子 2i+2；自底向上建堆复杂度 O(n)"),
                        List.of("求海量数据最大的 K 个数，应维护容量为 K 的小顶堆而非大顶堆"),
                        List.of(q("从 n 个数中高效找出最大的 K 个数，用哪种堆最省空间？", List.of("A. 大小 K 的小顶堆", "B. 大小 K 的大顶堆", "C. 大小 n 的大顶堆", "D. 队列"), "A", "堆顶是前 K 大里的门槛值，新数大于堆顶才替换，空间仅 O(K)。"))),
                new NodeSeed(2, "ds_graph", "图遍历与拓扑排序", "方法", "CORE", 2,
                        "DFS 适合连通块与判环，BFS 求解无权图最短路；Kahn 入度队列法对 DAG 做拓扑排序并可检测有向环。",
                        List.of("邻接表遍历复杂度 O(V + E)", "有向图存在拓扑序列 ⇔ 是有向无环图 (DAG)"),
                        List.of("BFS 必须在入队瞬间标记 visited，而不是出队时标记，否则同一节点会重复入队"),
                        List.of(q("判断课程先修依赖是否存在循环冲突应使用？", List.of("A. 拓扑排序", "B. 堆排序", "C. 二分查找", "D. 并查集路径压缩"), "A", "有向图判环首选 Kahn 拓扑排序或三色 DFS。"))),
                new NodeSeed(2, "ds_sp", "最短路径与最小生成树", "定理", "CORE", 3,
                        "非负权单源最短路用堆优化 Dijkstra；含负权边用 Bellman-Ford/SPFA；无向图 MST 用 Kruskal（并查集）或 Prim。",
                        List.of("堆优化 Dijkstra: O((V + E) log V)，要求边权 ≥ 0", "Kruskal: 边按权排序 + 并查集判环，O(E log E)"),
                        List.of("含负权边时 Dijkstra 贪心失效，千万不要误用"),
                        List.of(q("Dijkstra 算法无法正确处理的图是？", List.of("A. 稀疏图", "B. 有环图", "C. 含负权边的图", "D. 有向图"), "C", "负权边会破坏已确定最短路节点不再更新的贪心前提。"))),

                new NodeSeed(3, "ds_bsearch", "二分查找与二分答案", "方法", "CORE", 2,
                        "不仅能查有序数组，还能对具有“单调可行性”的答案空间二分（如最小化最大值），核心在于统一闭/开区间不变量。",
                        List.of("mid = left + ((right - left) >> 1) 防整数溢出"),
                        List.of("死循环往往源于 mid 取整方向与区间收缩分支不匹配"),
                        List.of(q("在长度为 1024 的有序数组中二分查找最多比较约几次？", List.of("A. 5", "B. 10", "C. 32", "D. 512"), "B", "log2(1024) = 10 次左右。"))),
                new NodeSeed(3, "ds_backtrack", "回溯搜索与剪枝", "方法", "IMPORTANT", 2,
                        "在决策树上按“选择 -> 递归 -> 撤销选择”穷举排列组合子集，利用排序去重与可行性剪枝削减无效分支。",
                        List.of("同层去重: if (i > start && nums[i] == nums[i-1]) continue"),
                        List.of("组合与排列的区别在于：组合传 start 索引避免回头，排列用 used 数组"),
                        List.of(q("回溯框架中每次递归返回后最核心的动作是？", List.of("A. 排序数组", "B. 撤销当前选择恢复现场", "C. 清空结果集", "D. 重建栈"), "B", "恢复现场保证兄弟分支状态干净。"))),
                new NodeSeed(3, "ds_greedy", "贪心策略与交换论证", "方法", "IMPORTANT", 2,
                        "每步局部最优最终导出全局最优，需通过贪心选择性质与交换论证（如区间调度按右端点排序）验证正确性。",
                        List.of("最多不重叠区间: 按右端点升序贪心选取"),
                        List.of("找零问题在非标准币值下贪心会失效，需改用完全背包 DP"),
                        List.of(q("区间调度求最多互不重叠活动数，应按什么排序？", List.of("A. 左端点升序", "B. 右端点升序", "C. 区间长度升序", "D. 随机顺序"), "B", "结束越早留给后续的空间越大。"))),
                new NodeSeed(3, "ds_dp1", "线性 DP 与背包模型", "方法", "CORE", 3,
                        "识别重叠子问题与最优子结构：明确 dp 状态含义、转移方程、初始条件与遍历顺序（0-1 背包容量倒序，完全背包正序）。",
                        List.of("0-1 背包一维压缩: for j = W downto w[i]: dp[j] = max(dp[j], dp[j-w[i]] + v[i])"),
                        List.of("一维 0-1 背包若正序遍历容量，会把同一物品重复装多次变成完全背包"),
                        List.of(q("一维数组实现 0-1 背包时，内层容量循环为什么必须倒序？", List.of("A. 运行更快", "B. 防止同一物品被重复放入多次", "C. 避免数组越界", "D. 代码更短"), "B", "倒序保证读取的 dp[j-w[i]] 来自上一层而非本层已更新值。"))),
                new NodeSeed(3, "ds_dp2", "区间 DP 与树形 DP", "方法", "IMPORTANT", 3,
                        "区间 DP 按区间长度 len 从小到大枚举切分点 k；树形 DP 借助后序 DFS 自底向上合并子树状态（如打家劫舍 III）。",
                        List.of("区间 DP 模板: for len=2..n, for l=0..n-len, for k=l..r-1"),
                        List.of("区间 DP 若按左端点正序外循环，计算 dp[l][r] 时所需的 dp[k+1][r] 尚未算出"),
                        List.of(q("区间 DP 最外层循环通常按什么维度递推？", List.of("A. 区间长度从小到大", "B. 左端点从小到大", "C. 切分点 k", "D. 元素值大小"), "A", "保证短区间状态先于长区间计算完成。")))
        );

        Map<String, Long> idMap = insertNodes(nodeMapper, cid, nodes);
        List<EdgeSeed> edges = List.of(
                new EdgeSeed("ds_big_o", "ds_list", "PREREQUISITE", "操作分析"),
                new EdgeSeed("ds_list", "ds_stack", "PREREQUISITE", "受限线性表"),
                new EdgeSeed("ds_list", "ds_twoptr", "PREREQUISITE", "区间优化"),
                new EdgeSeed("ds_stack", "ds_mono", "PREREQUISITE", "单调维护"),
                new EdgeSeed("ds_twoptr", "ds_mono", "RELATED", "窗口最值"),
                new EdgeSeed("ds_stack", "ds_tree", "PREREQUISITE", "遍历辅助"),
                new EdgeSeed("ds_tree", "ds_bst", "PREREQUISITE", "有序扩展"),
                new EdgeSeed("ds_tree", "ds_heap", "PREREQUISITE", "完全二叉树"),
                new EdgeSeed("ds_stack", "ds_graph", "PREREQUISITE", "DFS/BFS"),
                new EdgeSeed("ds_heap", "ds_sp", "PREREQUISITE", "优先队列优化"),
                new EdgeSeed("ds_graph", "ds_sp", "PREREQUISITE", "带权求解"),
                new EdgeSeed("ds_big_o", "ds_bsearch", "PREREQUISITE", "对数查找"),
                new EdgeSeed("ds_tree", "ds_backtrack", "PREREQUISITE", "决策树搜索"),
                new EdgeSeed("ds_bsearch", "ds_greedy", "RELATED", "单调贪心"),
                new EdgeSeed("ds_backtrack", "ds_dp1", "PREREQUISITE", "记忆化演进"),
                new EdgeSeed("ds_greedy", "ds_dp1", "RELATED", "全局最优对比"),
                new EdgeSeed("ds_dp1", "ds_dp2", "PREREQUISITE", "高维状态"),
                new EdgeSeed("ds_tree", "ds_dp2", "PREREQUISITE", "树上后序DP")
        );
        insertEdges(edgeMapper, cid, idMap, edges);
    }

    private static void seedJavaCore(KgCourseMapper courseMapper,
                                     KgChapterMapper chapterMapper,
                                     KgNodeMapper nodeMapper,
                                     KgEdgeMapper edgeMapper) {
        Long cid = insertCourse(courseMapper, "java_core", "Java 后端核心体系",
                "从 JVM 底层、高并发锁原理到 Spring 与数据库架构的系统图谱",
                "#f59e0b", "Java", 3);

        insertChapter(chapterMapper, cid, 1, "JVM 与集合框架", "内存区域、GC 回收、类加载与 HashMap 源码");
        insertChapter(chapterMapper, cid, 2, "Java 并发编程", "JMM/volatile、synchronized、AQS 与线程池");
        insertChapter(chapterMapper, cid, 3, "Spring 与存储引擎", "IoC/AOP 事务、InnoDB 索引 MVCC 与 Redis 缓存");

        List<NodeSeed> nodes = List.of(
                new NodeSeed(1, "jv_mem", "JVM 内存区域", "概念", "CORE", 1,
                        "线程共享堆与元空间，线程私有虚拟机栈、本地方法栈与程序计数器。堆按分代划分为新生代（Eden + S0/S1）与老年代。",
                        List.of("线程私有: PC寄存器 / 虚拟机栈 / 本地方法栈", "线程共享: Java 堆 / 元空间(直接内存)"),
                        List.of("JDK 8 后字符串常量池位于堆中，而方法区实现由永久代改为使用本地内存的元空间"),
                        List.of(q("以下哪块 JVM 区域属于线程私有且不会发生 OOM？", List.of("A. 堆", "B. 程序计数器", "C. 元空间", "D. 虚拟机栈"), "B", "程序计数器是唯一规范中未定义 OutOfMemoryError 的区域。"))),
                new NodeSeed(1, "jv_gc", "垃圾回收与 G1/ZGC", "原理", "CORE", 2,
                        "通过可达性分析（GC Roots）标记存活对象；分代回收结合复制、标记-清除、标记-整理，G1 按 Region 预测停顿时间。",
                        List.of("新生代: 复制算法；老年代: 标记-整理 / 并发标记清除"),
                        List.of("Minor GC 频繁往往因 Eden 过小，Full GC 频繁需排查大对象晋升或内存泄漏"),
                        List.of(q("判断对象是否存活的 Java 主流算法是？", List.of("A. 引用计数法", "B. 可达性分析算法", "C. 轮询法", "D. 哈希法"), "B", "可达性分析可解决循环引用问题。"))),
                new NodeSeed(1, "jv_cl", "类加载与双亲委派", "概念", "IMPORTANT", 2,
                        "加载→验证→准备→解析→初始化。双亲委派优先委派父加载器加载，保障核心类库安全不被篡改，SPI 通过线程上下文类加载器打破。",
                        List.of("Bootstrap → Platform/Ext → Application ClassLoader"),
                        List.of("准备阶段仅给 static 变量赋零值，真正赋值在初始化阶段执行 <clinit>"),
                        List.of(q("双亲委派模型的核心安全作用是？", List.of("A. 加速网络传输", "B. 防止核心 API 如 java.lang.String 被篡改与重复加载", "C. 减少内存占用", "D. 自动回收垃圾"), "B", "核心类总由启动类加载器加载，保证唯一与安全。"))),
                new NodeSeed(1, "jv_map", "HashMap 源码与扩容", "原理", "CORE", 2,
                        "JDK 8 采用数组 + 链表 + 红黑树（链表长度 ≥ 8 且数组容量 ≥ 64 树化）。容量恒为 2 的幂以便用 (n-1)&hash 定位及高位快拆扩容。",
                        List.of("桶下标 = (n - 1) & (h ^ (h >>> 16))", "默认初始容量 16，负载因子 0.75"),
                        List.of("链表长度达到 8 但数组长度小于 64 时优先扩容而非立刻树化"),
                        List.of(q("JDK 8 中 HashMap 链表转为红黑树的两个同时条件是？", List.of("A. 链长≥8 且 数组容量≥64", "B. 链长≥6 且 容量≥32", "C. 只要链长≥8", "D. 负载因子>1"), "A", "小于 64 时会先执行 resize() 扩容。"))),
                new NodeSeed(1, "jv_cmap", "ConcurrentHashMap 并发安全", "原理", "IMPORTANT", 3,
                        "JDK 8 摒弃分段锁，改用 CAS + synchronized 锁单个桶头节点，读操作依托 volatile 与不可变节点几乎完全无锁。",
                        List.of("空桶写入: CAS；哈希冲突写入: synchronized(头节点) + 多线程协助扩容"),
                        List.of("ConcurrentHashMap 的 key 和 value 都不允许为 null，避免并发下二义性"),
                        List.of(q("JDK 8 ConcurrentHashMap 写入冲突桶时锁住的粒度是？", List.of("A. 整张表", "B. Segment 分段", "C. 单个哈希桶头节点", "D. 整个 JVM"), "C", "锁粒度细化至单桶头节点，并发度大幅提升。"))),

                new NodeSeed(2, "jv_jmm", "JMM 与 volatile", "原理", "CORE", 2,
                        "JMM 屏蔽硬件内存差异；volatile 借内存屏障保障可见性与禁止指令重排序（有序性），但不保证复合操作的原子性。",
                        List.of("双重检查单例 DCL 必须给 instance 加 volatile 防半初始化对象逸出"),
                        List.of("volatile int count; count++ 依然不是线程安全的，需用 AtomicInteger"),
                        List.of(q("volatile 关键字可以保证以下哪些特性？", List.of("A. 原子性与可见性", "B. 可见性与有序性", "C. 仅原子性", "D. 三者全保证"), "B", "volatile 不保证复合运算的原子性。"))),
                new NodeSeed(2, "jv_sync", "synchronized 锁升级", "原理", "CORE", 2,
                        "对象头 Mark Word 记录锁状态，随竞争加剧由 无锁 → 偏向锁 → 轻量级锁（CAS 自旋） → 重量级锁（Monitor 阻塞）演进。",
                        List.of("字节码层面通过 monitorenter / monitorexit 指令实现可重入互斥"),
                        List.of("锁消除与锁粗化是 JIT 编译器在运行时自动执行的优化"),
                        List.of(q("synchronized 属于哪种锁特性？", List.of("A. 非可重入锁", "B. 可重入、非公平锁", "C. 公平锁", "D. 读写分离锁"), "B", "同一线程再次进入同一锁对象计数器递增，且默认非公平。"))),
                new NodeSeed(2, "jv_aqs", "AQS 与 ReentrantLock", "原理", "CORE", 3,
                        "AQS 维护 volatile int state 与 CLH 双向等待队列，支撑 ReentrantLock、CountDownLatch、Semaphore 等绝大多数同步器。",
                        List.of("独占模式: tryAcquire/tryRelease；共享模式: tryAcquireShared"),
                        List.of("使用 ReentrantLock 务必在 finally 块中 unlock()，避免异常导致死锁"),
                        List.of(q("AQS 底层记录同步状态的核心字段是？", List.of("A. volatile int state", "B. static String lock", "C. ArrayList queue", "D. ThreadLocal flag"), "A", "state 配合 CAS 原子更新决定锁/许可占用。"))),
                new NodeSeed(2, "jv_pool", "ThreadPoolExecutor 线程池", "概念", "CORE", 2,
                        "七大参数协同流转：核心线程 → 阻塞队列 → 最大线程 → 拒绝策略。生产禁止 Executors 默认无界队列/无限线程，必须手动配置。",
                        List.of("提交顺序: corePoolSize → workQueue → maximumPoolSize → RejectedExecutionHandler"),
                        List.of("注意是先塞满阻塞队列再创建非核心线程，而非先扩到最大线程！"),
                        List.of(q("当核心线程全忙且新任务到来时，线程池下一步会做什么？", List.of("A. 立即创建非核心线程", "B. 尝试放入阻塞队列 workQueue", "C. 直接触发拒绝策略", "D. 销毁旧线程"), "B", "先入阻塞队列，队列满后才扩建非核心线程至 maximumPoolSize。"))),
                new NodeSeed(2, "jv_tl", "ThreadLocal 与内存泄漏", "原理", "IMPORTANT", 2,
                        "每个 Thread 内部持有 ThreadLocalMap，Entry 的 key 是对 ThreadLocal 的弱引用而 value 是强引用，线程池复用下用完必须 remove()。",
                        List.of("try { tl.set(val); ... } finally { tl.remove(); }"),
                        List.of("不调用 remove() 不仅可能内存泄漏，还会在线程池复用时串掉上一个用户的上下文！"),
                        List.of(q("线程池场景使用 ThreadLocal 后必须在 finally 中做什么？", List.of("A. 调用 gc()", "B. 调用 remove()", "C. 重新 new Thread", "D. 置为 static"), "B", "调用 remove() 清除当前线程的 Entry 防止脏数据与泄漏。"))),

                new NodeSeed(3, "jv_ioc", "Spring IoC 与 Bean 生命周期", "概念", "CORE", 2,
                        "实例化 → 属性填充 → Aware 回调 → BeanPostProcessor 前置 → 初始化 → 后置（AOP 代理在此生成）→ 使用 → 销毁。三级缓存化解构造外循环依赖。",
                        List.of("三级缓存: singletonObjects / earlySingletonObjects / singletonFactories"),
                        List.of("构造器注入循环依赖无法通过三级缓存解决，需重构设计或 @Lazy"),
                        List.of(q("Spring AOP 动态代理对象在常规情况下是在生命周期哪一步创建的？", List.of("A. BeanPostProcessor 后置处理", "B. 销毁阶段", "C. 类加载阶段", "D. SQL 解析阶段"), "A", "通常在 AbstractAutoProxyCreator.postProcessAfterInitialization 完成。"))),
                new NodeSeed(3, "jv_aop", "Spring AOP 与声明式事务", "方法", "CORE", 2,
                        "基于动态代理（JDK/CGLIB）织入切面；@Transactional 常见失效坑包括同类内部自调用、非 public 方法、异常被吞或抛受检异常未配 rollbackFor。",
                        List.of("@Transactional(rollbackFor = Exception.class)"),
                        List.of("同类 this.methodB() 绕过了代理对象，导致 methodB 上的事务注解完全不生效"),
                        List.of(q("下列哪种情况会导致 @Transactional 注解失效？", List.of("A. 配置 rollbackFor=Exception.class", "B. 同类内部直接 this 调用另一个带事务的方法", "C. 抛出 RuntimeException", "D. 方法为 public"), "B", "自调用不经过 Spring 代理对象，切面不会拦截。"))),
                new NodeSeed(3, "jv_idx", "MySQL InnoDB B+ 树索引", "原理", "CORE", 2,
                        "B+ 树非叶子节点只存索引键、叶子节点存完整行（聚簇索引）并双向链表串联，3 层即可支撑千万级数据并极大优化范围查询。",
                        List.of("联合索引 (a,b,c) 遵循最左前缀原则；覆盖索引可避免回表"),
                        List.of("对索引列做函数计算、隐式类型转换或前置 % 通配会导致索引失效"),
                        List.of(q("MySQL InnoDB 选用 B+ 树而非 B 树的关键原因之一是？", List.of("A. 树更深", "B. 非叶子不存行数据导致扇出更大、树更矮，且叶子链表利好范围扫描", "C. 不需要磁盘 IO", "D. 只支持等值查询"), "B", "单页可存更多指针，显著减少磁盘 IO 次数。"))),
                new NodeSeed(3, "jv_mvcc", "MVCC 与事务隔离级别", "原理", "CORE", 3,
                        "通过隐藏列 trx_id / roll_pointer、Undo Log 版本链与 ReadView 实现快照读无锁并发；RR 级别复用首次 ReadView 并用间隙锁防幻读。",
                        List.of("RC: 每次 SELECT 新建 ReadView；RR: 事务首次 SELECT 复用同一 ReadView"),
                        List.of("当前读（SELECT ... FOR UPDATE / UPDATE）绕过快照读，会加行锁/临键锁"),
                        List.of(q("InnoDB 可重复读（RR）下避免快照读出现不可重复读的核心机制是？", List.of("A. 表级锁", "B. 同一事务内复用首次生成的 ReadView", "C. 关闭 Undo Log", "D. 禁用索引"), "B", "复用同一 ReadView 使可见性判断保持一致。"))),
                new NodeSeed(3, "jv_redis", "Redis 缓存高可用与三大问题", "方法", "CORE", 2,
                        "区分缓存穿透（布隆过滤器/空值缓存）、缓存击穿（热点 key 互斥锁/逻辑过期）、缓存雪崩（随机过期时间/多级缓存/限流降级）。",
                        List.of("穿透: 查库不存在 ⇒ 布隆过滤器；击穿: 单热点失效 ⇒ 互斥锁；雪崩: 大批同失效 ⇒ 随机 TTL"),
                        List.of("更新数据库与缓存常用 Cache-Aside 模式：先更新数据库，再删除缓存"),
                        List.of(q("大量缓存 Key 在同一秒集体过期导致数据库被打垮属于哪种问题？", List.of("A. 缓存穿透", "B. 缓存击穿", "C. 缓存雪崩", "D. 脏读"), "C", "大批 Key 同时失效称为缓存雪崩，常加随机过期偏移打散。")))
        );

        Map<String, Long> idMap = insertNodes(nodeMapper, cid, nodes);
        List<EdgeSeed> edges = List.of(
                new EdgeSeed("jv_mem", "jv_gc", "PREREQUISITE", "分代回收"),
                new EdgeSeed("jv_mem", "jv_cl", "PREREQUISITE", "元空间加载"),
                new EdgeSeed("jv_mem", "jv_map", "PREREQUISITE", "对象与数组"),
                new EdgeSeed("jv_map", "jv_cmap", "PREREQUISITE", "并发演进"),
                new EdgeSeed("jv_mem", "jv_jmm", "PREREQUISITE", "内存语义"),
                new EdgeSeed("jv_jmm", "jv_sync", "PREREQUISITE", "管程互斥"),
                new EdgeSeed("jv_jmm", "jv_aqs", "PREREQUISITE", "CAS+volatile"),
                new EdgeSeed("jv_sync", "jv_cmap", "RELATED", "桶头锁机制"),
                new EdgeSeed("jv_aqs", "jv_pool", "PREREQUISITE", "阻塞队列与锁"),
                new EdgeSeed("jv_pool", "jv_tl", "PREREQUISITE", "线程复用风险"),
                new EdgeSeed("jv_cl", "jv_ioc", "PREREQUISITE", "反射装配"),
                new EdgeSeed("jv_ioc", "jv_aop", "PREREQUISITE", "后置代理织入"),
                new EdgeSeed("jv_aop", "jv_mvcc", "RELATED", "声明式事务落地"),
                new EdgeSeed("jv_idx", "jv_mvcc", "PREREQUISITE", "行锁与版本链"),
                new EdgeSeed("jv_idx", "jv_redis", "RELATED", "读写加速架构")
        );
        insertEdges(edgeMapper, cid, idMap, edges);
    }

    private static QuizSeed q(String stem, List<String> options, String answer, String explanation) {
        return new QuizSeed(stem, options, answer, explanation);
    }

    private static Long insertCourse(KgCourseMapper mapper,
                                     String key,
                                     String title,
                                     String subtitle,
                                     String accent,
                                     String subjectHint,
                                     int sortOrder) {
        KgCourse c = new KgCourse();
        c.setCourseKey(key);
        c.setTitle(title);
        c.setSubtitle(subtitle);
        c.setAccentColor(accent);
        c.setSubjectHint(subjectHint);
        c.setSortOrder(sortOrder);
        c.setCreatedAt(new Date());
        mapper.insert(c);
        return c.getId();
    }

    private static void insertChapter(KgChapterMapper mapper,
                                      Long courseId,
                                      int chapterNo,
                                      String title,
                                      String description) {
        KgChapter ch = new KgChapter();
        ch.setCourseId(courseId);
        ch.setChapterNo(chapterNo);
        ch.setTitle(title);
        ch.setDescription(description);
        mapper.insert(ch);
    }

    private static Map<String, Long> insertNodes(KgNodeMapper mapper, Long courseId, List<NodeSeed> seeds) {
        Map<String, Long> idByKey = new HashMap<>();
        int idx = 1;
        Date now = new Date();
        for (NodeSeed s : seeds) {
            KgNode n = new KgNode();
            n.setCourseId(courseId);
            n.setChapterNo(s.chapterNo());
            n.setNodeKey(s.key());
            n.setTitle(s.title());
            n.setSummary(s.summary());
            n.setFormulasJson(CommunityUserHelper.toJson(s.formulas()));
            n.setPitfallsJson(CommunityUserHelper.toJson(s.pitfalls()));
            n.setQuizJson(CommunityUserHelper.toJson(s.quizzes()));
            n.setDifficulty(s.difficulty());
            n.setImportance(s.importance());
            n.setNodeType(s.nodeType());
            n.setSortOrder(idx++);
            n.setCreatorId(0L);
            n.setCreatedAt(now);
            mapper.insert(n);
            idByKey.put(s.key(), n.getId());
        }
        return idByKey;
    }

    private static void insertEdges(KgEdgeMapper mapper,
                                    Long courseId,
                                    Map<String, Long> idByKey,
                                    List<EdgeSeed> seeds) {
        for (EdgeSeed e : seeds) {
            Long fromId = idByKey.get(e.fromKey());
            Long toId = idByKey.get(e.toKey());
            if (fromId == null || toId == null || fromId.equals(toId)) continue;
            KgEdge edge = new KgEdge();
            edge.setCourseId(courseId);
            edge.setFromNodeId(fromId);
            edge.setToNodeId(toId);
            edge.setRelationType(e.relationType());
            edge.setLabel(e.label());
            mapper.insert(edge);
        }
    }
}
