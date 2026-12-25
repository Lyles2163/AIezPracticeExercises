# Cloudflare Turnstile 测试态与 30 天登录态失效排查及修复报告

- **日期**：2026-12-23
- **涉及仓库**：
  - 前端：`f:\AAAJAVA\code\EZ_frontend`
  - 后端：`f:\AAAJAVA\code\ezPracticeExercises`
- **关联范围**：Cloudflare Turnstile 前端构建与服务端验签、JWT 签发与 Redis TTL、前端登录态持久化与 401/403 处理、Gateway / Nginx / Cloudflare 代理与缓存头

---

## 一、排查结论总览

| 编号 | 问题现象 | 核心根因 | 影响层级 |
| :---: | :--- | :--- | :--- |
| **Bug 1** | 线上登录弹窗中 Cloudflare Turnstile 出现红框提示：**「仅用于测试。如果看到，请向站点所有者报告」**，而此前一直正常 | `env.config.ts` 顶层提交值为 `ACTIVE_ENV = 'develop'`（内含 Cloudflare 官方测试密钥 `1x00000000000000000000AA`），且 `resolveEnvName('production')` 刻意忽略 Vite 生产模式而回退到 `ACTIVE_ENV`。直接执行 `npm run build` / `vite build` 时，`vite.config.ts` 的 `define` 将测试密钥与 67 个 `.js.map` 强行打入生产 `dist/`（覆盖了 `.env` 中的正式密钥），且缺少构建期防呆校验。 | 前端构建配置、发布脚本、Nginx/桌宠代理域名及后端 Cloudflare 真实 IP 提取 |
| **Bug 2** | 网站已设置登录有效期为 30 天，但每次访问或重新打开网站都要求重新登录 | **四层复合缺陷**：① 前端登录默认 `remember = false`（常规与 OAuth 均默认落入 `sessionStorage` 并清除 `localStorage`，关闭/重开即失活）；② 后端 30 天有效期（`2592000000`）误改在**不签发 JWT 的 `UserModule`**，真正签发 JWT 的 `AuthModule` / `CommonJwt` 仍为 24h / 2h（且 Nacos 模板为 2h）；③ 前端 `request.ts` 对 HTTP `403`（权限不足或 Cloudflare WAF 拦截）也执行了清令牌跳登录；④ 网关 401 与动态 API 缺少 `Cache-Control: no-store` / `Vary: Authorization`，存在 Cloudflare 代理缓存 `.png` 头像等路径 401 响应与跨源/协议导致 `localStorage` 隔离的风险。 | 前端登录态/请求层、后端 `CommonJwt` / `AuthModule` / `GatewayModule`、Nginx 与 Cloudflare 代理配置 |

---

## 二、Bug 1：Cloudflare Turnstile 显示“仅用于测试”

### 2.1 问题现象

用户在站点登录页触发「登录安全验证」弹窗时，Cloudflare Turnstile 组件底部出现红色警示条：

> **仅用于测试。如果看到，请向站点所有者报告**

该提示由 Cloudflare 官方前端脚本在检测到**测试专用站点密钥**（`1x00000000000000000000AA`、`2x00000000000000000000AB`、`3x00000000000000000000FF`）时强制渲染，表明当前线上加载的前端构建产物携带了测试 Site Key，而非正式 Site Key（`0x4AAAAAAGwv9IQVvq6cLBYa`）。

### 2.2 根因分析与时间线取证

1. **直接产物实证（修复前 `EZ_frontend/dist/`，构建时间 `2026-12-23 16:17:53`）**：
   - 检出 `dist/assets/request-BhFkB1pK.js` 中静态编译后的 `resolveTurnstileSiteKey` 为：
     ```js
     function s(e,t){return e?.trim()||t?.trim()||`1x00000000000000000000AA`}
     ```
   - `dist/assets/` 中完全找不到正式密钥 `0x4AAAAAAGwv9IQVvq6cLBYa`，且同时生成了 **67 个 `.js.map` SourceMap 文件**（`product` 配置中 `sourcemap: false`，仅 `develop` 配置为 `true`）。
2. **为什么此前正常、近期突然变成测试态**：
   - `2026-12-15`（初始接入 Turnstile）：使用 Vite 原生 `.env`（正式密钥）+ `.env.development.local`（测试密钥），执行 `npm run build` 自动走 `production` 模式读取 `.env`，表现正常。
   - `2026-12-16`（提交 `96ef8a3`）：引入单文件配置 `env.config.ts`（默认 `ACTIVE_ENV = 'develop'`），并在 `vite.config.ts` 中通过 `define` 将 `import.meta.env.VITE_TURNSTILE_SITE_KEY` 强制覆写为 `profile.turnstileSiteKey`（优先级高于 `.env`）。同时 `resolveEnvName(explicit)` 仅识别 `'develop' | 'product'`，对 Vite 构建默认传入的 `mode = 'production'` 直接回退到 `ACTIVE_ENV`（`'develop'`）。
   - `2026-12-17` ~ `2026-12-23`：通过 `deploy/build-release.ps1`（内部调用 `npm run build:prod`，显式传 `--mode product`）打包时正常；但 `2026-12-23` 修正 `.env`（提交 `ff51ec9`）后直接执行了常规 `npm run build`（即 `vite build`，`command='build'`, `mode='production'`），导致 `resolveEnvName('production')` 回落到 `ACTIVE_ENV='develop'`，测试密钥 `1x00000000000000000000AA` 与 67 个 `.map` 文件静默打入 `dist/`。
3. **关联防护与代理缺口**：
   - `vite.config.ts` 缺少构建期防呆断言，无法阻止测试密钥进入生产构建。
   - `AuthModule` 的 `IpUtil.getClientIp()` 未优先读取 Cloudflare 透传头 `CF-Connecting-IP`，在 Cloudflare 代理模式下给 Turnstile `siteverify` 传入的 `remoteip` 及登录审计 IP 可能退化为代理节点 IP。
   - `deploy/nginx/ezupwork.cn.conf` 的 `server_name` 与 `deploy/pet-proxy.mjs` 的 `DEFAULT_ALLOWED_ORIGINS` 未包含 `ezupwork.l2.ink`。

### 2.3 具体修改位置与内容

| 文件路径 | 修改内容 |
| :--- | :--- |
| [env.config.ts](file:///f:/AAAJAVA/code/EZ_frontend/env.config.ts) | 新增 `isCloudflareTestSiteKey()` 识别工具；更新 `resolveEnvName(explicit?, command?)` 与 `getEnvConfig(explicit?, command?)`：显式 `'develop' \| 'product'` 优先，当 `command === 'build'` 或 `explicit === 'production'` 时默认锁定 `'product'`，本地 `npm run dev`（`command === 'serve'`）仍沿用 `ACTIVE_ENV`（`'develop'`）。 |
| [vite.config.ts](file:///f:/AAAJAVA/code/EZ_frontend/vite.config.ts) | 解构 `{ command, mode }` 并传入 `getEnvConfig(process.env.APP_ENV \|\| mode, command)`；新增构建期防呆守卫：若生产构建（`command === 'build' && profile.env === 'product'`）且启用 Turnstile 但密钥为空或命中 `isCloudflareTestSiteKey()`，直接中止构建抛错；启动/构建日志输出密钥类型摘要。 |
| [src/services/turnstile.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/services/turnstile.ts) | 导出 `isCloudflareTestSiteKey()`；在 `resolveTurnstileSiteKey()` 中增加运行期防呆告警：若在非本地回环公网域名下检测到测试密钥，立即在控制台输出单次 `console.error` 提示。 |
| [deploy/build-release.ps1](file:///f:/AAAJAVA/code/EZ_frontend/deploy/build-release.ps1) | 在既有校验“正式密钥存在于 `dist/assets/*.js`”基础上，增加禁止测试密钥作为默认回落被编入产物，以及 `sourcemap=false` 时禁止 `dist/assets/*.map` 残留的双重拦截。 |
| [deploy/nginx/ezupwork.cn.conf](file:///f:/AAAJAVA/code/EZ_frontend/deploy/nginx/ezupwork.cn.conf) | `server_name` 补齐 `ezupwork.l2.ink`；`/gw/` 反代透传 `CF-Connecting-IP`。 |
| [deploy/pet-proxy.mjs](file:///f:/AAAJAVA/code/EZ_frontend/deploy/pet-proxy.mjs) | `DEFAULT_ALLOWED_ORIGINS` 补齐 `https://ezupwork.l2.ink` 与 `http://ezupwork.l2.ink`。 |
| [AuthModule/.../IpUtil.java](file:///f:/AAAJAVA/code/ezPracticeExercises/AuthModule/src/main/java/org/leon/authmodule/util/IpUtil.java) | `getClientIp()` 优先读取 `CF-Connecting-IP`，缺失时依次回退 `X-Forwarded-For`、`X-Real-IP`、`remoteAddr`，确保 Cloudflare 代理下 Turnstile `remoteip` 与登录审计记录真实访客 IP。 |
| [vite-plugins/__tests__/envConfig.test.ts](file:///f:/AAAJAVA/code/EZ_frontend/vite-plugins/__tests__/envConfig.test.ts) & [src/services/__tests__/turnstile.spec.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/services/__tests__/turnstile.spec.ts) | 补充 `command='build'`、`mode='production'`、`build:dev` 显式覆盖与 `isCloudflareTestSiteKey` 单元测试。 |

### 2.4 修复前后行为对比

| 场景 | 修复前 | 修复后 |
| :--- | :--- | :--- |
| 执行 `npm run build` | `mode='production'` 回落到 `ACTIVE_ENV='develop'`，产物注入 `1x00000000000000000000AA`（测试态红框）并输出 67 个 `.js.map` | 默认锁定 `product` 配置，注入正式 Site Key `0x4AAAAAAGwv9IQVvq6cLBYa`，`sourcemap: false`（0 个 `.map`） |
| 执行 `npm run dev` | 使用 `develop` 配置（本地 `127.0.0.1:8100` + 测试密钥） | 行为不变，不影响本地开发调试 |
| 执行 `npm run build:dev` | 显式构建 `develop` 包 | 行为不变，显式 `--mode develop` 仍可按需构建开发包 |
| 误把 `product.turnstileSiteKey` 改为测试密钥并构建 | 静默通过并泄露到线上 | `vite.config.ts` 与 `build-release.ps1` 双重报错阻断构建 |
| Cloudflare 代理下后端获取客户端 IP | 优先 `X-Forwarded-For`，可能混入多层代理 IP | 优先 `CF-Connecting-IP`，准确透传给 Turnstile `siteverify` 与登录日志 |

---

## 三、Bug 2：30 天登录态在重开/访问网站时失效

### 3.1 问题现象

虽然已设置登录有效期为 30 天（`2592000000ms`），但用户登录成功后，一旦关闭标签页/浏览器或重新打开网站访问，仍被判定为未登录并要求重新登录。

### 3.2 根因分析（全链路四层定位）

#### 根因 A（前端存储桶主因）：默认关闭「记住我」，凭证仅存于 `sessionStorage`
- [useLogin.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/composables/useLogin.ts) 原初始化为 `const remember = ref(false)`。
- [stores/auth.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/stores/auth.ts) 中 `login()` 缺省 `nextRemember ?? false`、`loginByOAuth()` 缺省 `rememberMe = false`；`persist()` 在 `remember === false` 时写入 **`sessionStorage`**，并主动执行 `localStorage.removeItem('ez-auth')`。
- [OAuthCallback.vue](file:///f:/AAAJAVA/code/EZ_frontend/src/views/OAuthCallback.vue) 中 `consumeSavedOptions()` 默认 `let remember = false`，若用户从注册标签点击 GitHub/Google/Gitee 快捷登录（该标签不渲染勾选框），或移动端/跨站跳转丢失 `sessionStorage` 中的 `ez-oauth-remember`，同样降级为 `sessionStorage`。
- **结果**：浏览器关闭标签页/重开网站或新开窗口时 `sessionStorage` 被清空，`hydrate()` 在双桶中均读不到 `ez-auth`，直接跳回 `/login`。

#### 根因 B（后端签发与 Redis TTL 主因）：30 天配置写在了不签发 JWT 的 `UserModule`
- `2026-12-22` 提交 `dd508c7` 仅修改了 `UserModule/src/main/resources/application.yaml` 的 `leon.jwt.expiration: 2592000000`，而 **`UserModule` 不负责签发任何 JWT**。
- 实际签发 JWT 的链路为：`AuthController` → `AuthServiceImpl.issueLogin()` → `CommonJwt/JwtUtil.generateToken2()`：
  1. `AuthModule/src/main/resources/application.yaml` 中 `leon.jwt.*` 被整段注释；
  2. `CommonJwt/JwtConfig.java` 字段默认值为 `86400000`（**24 小时**，日志 `logs/auth-local.log:33` 实测证实初始化为 `86400000ms`）；
  3. `AuthServiceImpl.java` 另起炉灶使用 `@Value("${leon.jwt.expiration:7200000}")` 写 Redis（默认仅 **2 小时**，且不支持 Nacos 动态刷新，导致 Redis TTL 与 JWT `exp` 分裂）；
  4. 部署指南 `guides/云服务器快速部署指南.md` 中的 Nacos `common-jwt.yaml` 模板仍写为 `expiration: 7200000`（**2 小时**）。
- **结果**：即便用户手动勾选了「记住我」，签发出的令牌实际有效期仍是 **2 小时或 24 小时**，远短于预期的 30 天。

#### 根因 C（前端请求层误清态）：HTTP `403` 被当作登录失效清空令牌
- [request.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/api/request.ts) 的 `request()` 与 `requestBlob()` 原逻辑为 `if (res.status === 401 || res.status === 403)` 均触发 `unauthorizedHandler?.(reason)` → `auth.clear()`。
- 系统已登录状态下，打开任意页面都会由 `Header.vue`（`useUserAvatar`）与 `MandatoryEmailBindGate.vue`（`useEmailBindingGate`）自动并发请求 `/gw/user/profile`、`/gw/user/avatar/...`。
- 后端网关对过期/无效 Token 恒返回 HTTP **`401`**；而 HTTP **`403`** 来自权限不足、Nginx 防护或 **Cloudflare WAF / Bot Fight Mode / 速率限制拦截**。一旦任一请求命中 403，前端立刻销毁 `localStorage` 中有效的 30 天 Token 并踢回登录页。

#### 根因 D（Cloudflare 代理、缓存与来源隔离风险）
- **无 Cookie 依赖确认**：全站认证走 `Authorization: Bearer <JWT>` + `localStorage`，不依赖 `Set-Cookie`（不存在 SameSite/Secure Cookie 丢失问题）。
- **静态后缀默认缓存风险**：Cloudflare 代理默认缓存 `.png` / `.jpg` / `.webp` 等后缀 URL（包含 `/gw/user/avatar/*.png`、`/gw/ai/imagegen/files/*.png`）。修复前 `JwtAuthGlobalFilter.unauthorizedResponse()` 返回 401 时未设置 `Cache-Control: no-store`，且网关与 Nginx `/gw/` 未补全 `Cache-Control: no-store` / `Vary: Authorization`。若无令牌请求曾触发 401 或配置了较宽的 Cloudflare Cache Rule，边缘节点可能缓存异常响应或忽略 `Authorization` 头，进而触发前端 401 清态循环。
- **跨协议 / 跨域名 `localStorage` 隔离**：浏览器 `localStorage` 严格按 `origin`（协议 + 域名 + 端口）隔离。若同时存在 `http://` 与 `https://`，或 `ezupwork.cn` / `www.ezupwork.cn` / `ezupwork.l2.ink` 混用且未做统一跳转，在不同入口重新打开网站会读取到空的 `localStorage`。

### 3.3 具体修改位置与内容

#### 前端修改（`f:\AAAJAVA\code\EZ_frontend`）

| 文件路径 | 修改内容 |
| :--- | :--- |
| [src/composables/useLogin.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/composables/useLogin.ts) | `remember` 默认值由 `ref(false)` 改为 `ref(true)`，默认持久化到 `localStorage` 实现 30 天免登录（仍保留勾选框供公共设备关闭）。 |
| [src/views/Login.vue](file:///f:/AAAJAVA/code/EZ_frontend/src/views/Login.vue) | 勾选框文案更新为「记住我（30 天免登录）（取消勾选则关闭标签页后失效）」，准确传达默认行为。 |
| [src/views/OAuthCallback.vue](file:///f:/AAAJAVA/code/EZ_frontend/src/views/OAuthCallback.vue) | `consumeSavedOptions()` 中 `remember` 默认改为 `true`，仅当用户显式取消勾选（写入 `'0'`）时退回 `sessionStorage`，防止跨站 OAuth 回调或移动端丢 `sessionStorage` 时降级失活。 |
| [src/stores/auth.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/stores/auth.ts) | `login()` 与 `loginByOAuth()` 默认 `remember = true`；`parse()` 兼容 10 位秒级与 13 位毫秒级 `exp`；新增 `window` `storage` 事件监听，实现多标签页登录/退出状态实时同步。 |
| [src/api/auth.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/api/auth.ts) | `toMillis()` 校验 `raw > 0` 并兼容 10 位秒级时间戳（`< 1e12` 自动乘 `1000`），避免秒/毫秒单位差异导致误判立即过期。 |
| [src/api/request.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/api/request.ts) | 将 `401` 与 `403` 分离处理：`request()` 与 `requestBlob()` 仅在 HTTP `401` 时调用 `unauthorizedHandler` 清态跳登录；HTTP `403` 抛出 `AuthError(msg, 403)` 但**绝不清空登录态**。 |
| [src/router/index.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/router/index.ts) | `setUnauthorizedHandler((reason) => ...)` 增加防御性守卫 `if (reason.status !== 401) return`。 |
| [src/stores/__tests__/auth.spec.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/stores/__tests__/auth.spec.ts) & [src/composables/__tests__/useLogin.spec.ts](file:///f:/AAAJAVA/code/EZ_frontend/src/composables/__tests__/useLogin.spec.ts) | 新增覆盖默认 `localStorage` 持久化、模拟关闭标签页重水合、显式关闭记住我、OAuth 默认持久化、秒/毫秒 `exp` 兼容、以及 `401` 清态 / `403` 保态的单元测试。 |

#### 后端与代理修改（`f:\AAAJAVA\code\ezPracticeExercises`）

| 文件路径 | 修改内容 |
| :--- | :--- |
| [CommonJwt/.../JwtConfig.java](file:///f:/AAAJAVA/code/ezPracticeExercises/CommonJwt/src/main/java/org/leon/commonjwt/config/JwtConfig.java) | `expiration` 默认值由 `86400000`（24 小时）调整为 `2592000000L`（30 天）。 |
| [AuthModule/src/main/resources/application.yaml](file:///f:/AAAJAVA/code/ezPracticeExercises/AuthModule/src/main/resources/application.yaml) | 显式启用 `leon.jwt.expiration: ${JWT_EXPIRATION_MS:2592000000}`（未在 Nacos 覆写时默认 30 天，不硬编码 `secret`）。 |
| [AuthModule/.../AuthServiceImpl.java](file:///f:/AAAJAVA/code/ezPracticeExercises/AuthModule/src/main/java/org/leon/authmodule/service/impl/AuthServiceImpl.java) | 注入可选 `JwtConfig` 并通过 `resolveJwtExpirationMillis()` 优先读取 `jwtConfig.getExpiration()`（兜底默认 `2592000000L`），彻底消除 Redis TTL（原 2h）与 JWT `exp`（原 24h）分裂及 Nacos 热刷新不同步问题。 |
| [GatewayModule/.../JwtAuthGlobalFilter.java](file:///f:/AAAJAVA/code/ezPracticeExercises/GatewayModule/src/main/java/org/leon/gatewaymodule/filter/JwtAuthGlobalFilter.java) | `unauthorizedResponse()` 写入 `Cache-Control: no-store`、`Vary: Authorization` 与 UTF-8 编码；通过 `beforeCommit` 为未自定义 `Cache-Control` 的动态 API 补充 `Cache-Control: no-store`（保留 SSE `no-cache, no-transform` 与头像 `private, max-age=86400`），并为鉴权响应追加 `Vary: Authorization`，杜绝 Cloudflare 缓存 401 或跨用户复用鉴权响应。 |
| [deploy/.env.example](file:///f:/AAAJAVA/code/ezPracticeExercises/deploy/.env.example) & [guides/云服务器快速部署指南.md](file:///f:/AAAJAVA/code/ezPracticeExercises/guides/云服务器快速部署指南.md) | 新增 `JWT_EXPIRATION_MS=2592000000` 说明，并将 Nacos `common-jwt.yaml` 模板更新为 30 天（`2592000000`）。 |
| [deploy/nginx-ez.conf](file:///f:/AAAJAVA/code/ezPracticeExercises/deploy/nginx-ez.conf) | 登录/鉴权路径透传 `CF-Connecting-IP` 与 `X-Forwarded-Proto`，为 `/auth/*` 增加 `Cache-Control: no-store, private`，为业务 API 增加 `Vary: Authorization`。 |
| [AuthModule/.../AuthJwtExpirationAndIpTest.java](file:///f:/AAAJAVA/code/ezPracticeExercises/AuthModule/src/test/java/org/leon/authmodule/service/impl/AuthJwtExpirationAndIpTest.java) | 新增单元测试验证 30 天默认 JWT 签发（`exp - iat ≈ 2592000000ms`）、`AuthServiceImpl` Redis TTL 与 `JwtConfig` 同步、以及 `IpUtil` 优先读取 `CF-Connecting-IP`。 |

### 3.4 修复前后行为对比

| 维度 | 修复前 | 修复后 |
| :--- | :--- | :--- |
| 默认登录存储位置 | `remember` 默认 `false` → 写入 `sessionStorage` 并清 `localStorage` | `remember` 默认 `true` → 写入 `localStorage`（用户取消勾选时写入 `sessionStorage`） |
| 关闭浏览器 / 重开网站 / 新开标签页 | `sessionStorage` 被清空 → 每次都跳转 `/login` 重新登录 | 从 `localStorage` 同步水合未过期 Token，30 天内免重新登录 |
| 第三方 OAuth 登录（GitHub/Google/Gitee） | 未勾选或跨站丢 `sessionStorage` 时默认写 `sessionStorage` | 默认写 `localStorage`（30 天免登录） |
| 后端签发 JWT 有效期 | `AuthModule` 实际走 `JwtConfig` 24h 或 Nacos 2h（仅误改了 `UserModule`） | `CommonJwt` / `AuthModule` 默认统一为 `2592000000ms`（30 天），且 Redis TTL 与 JWT `exp` 严格一致 |
| 遇到 HTTP `403`（权限不足 / Cloudflare WAF） | 误触发 `unauthorizedHandler` 清空登录态并踢回登录页 | 抛出 `AuthError(403)` 提示受限，保留当前有效 30 天登录态 |
| Cloudflare 代理/缓存对 `/gw/*` 与 401 的影响 | 401 与常规接口缺少 `Cache-Control: no-store` 与 `Vary: Authorization` | 网关与 Nginx 统一返回 `no-store` / `Vary: Authorization`（不破坏 SSE 与头像私有缓存） |

---

## 四、本地自动化测试与构建验证记录

1. **前端全量单元测试**（`f:\AAAJAVA\code\EZ_frontend`）：
   - 执行 `npm run test`：
     - `test:node`：**39/39 通过**（含 `envConfig.test.ts` 与 `pet-proxy.test.mjs`）
     - `test:vitest`：**67/67 测试文件通过，475 项通过**（1 项既有跳过，无新增失败；含新增 `auth.spec.ts`、更新的 `turnstile.spec.ts` 与 `useLogin.spec.ts`）
2. **前端类型检查与生产构建**（`f:\AAAJAVA\code\EZ_frontend`）：
   - 执行 `npm run build`：`vue-tsc` 零错误，`vite build` 正常产出 `dist/`。
   - 产物防呆校验结果：
     - `dist/assets/*.js` 命中正式 Turnstile Site Key `0x4AAAAAAGwv9IQVvq6cLBYa`（`prodHits=1`）
     - 测试密钥回落命中数 `testFallbackHits=0`
     - `dist/assets/*.map` 数量 `mapCount=0`
3. **后端编译与单元测试**（`f:\AAAJAVA\code\ezPracticeExercises`，JDK 21）：
   - 执行 `mvn -pl CommonJwt,AuthModule,GatewayModule -am test-compile test ...`：
     - `CommonJwt`、`LoggingModule`、`GatewayModule`、`AuthModule` 全部 **BUILD SUCCESS**
     - `AuthModule` 单元测试 **51/51 通过**（0 Failures，0 Errors；含新增 `AuthJwtExpirationAndIpTest` 与既有 `TurnstileVerifyServiceImplTest`、`AuthControllerTurnstileTest`、`OAuthLoginServiceTest` 等）

---

## 五、上线部署与人工验证步骤

> [!IMPORTANT]
> 代码修复已就绪，但以下 **3 项线上环境配置** 需在服务器 / 控制台核对同步，否则线上仍可能被 Nacos 旧值或旧 `dist/` 覆盖：

### 5.1 必做上线同步项

1. **同步更新 Nacos 配置中心 `common-jwt.yaml`（`DEFAULT_GROUP`）**：
   - 登录 Nacos 控制台检查 `common-jwt.yaml`。由于 Nacos 远程配置优先级高于服务内 `application.yaml`，若其中显式写着 `expiration: 7200000` 或 `86400000`，必须修改为：
     ```yaml
     leon:
       jwt:
         secret: "保持你现有的强随机密钥不变"
         expiration: 2592000000
     ```
2. **重新发布前后端产物**：
   - 前端：在 `f:\AAAJAVA\code\EZ_frontend` 执行 `.\deploy\build-release.ps1 -Upload`（或直接上传本次已重新生成的 `dist/` 目录并重载 Nginx），确保线上替换掉旧 `dist/`。
   - 后端：使用 JDK 21 重新打包并重启微服务（先确保 `CommonJwt` 参与反应器打包，再替换并重启 `AuthModule` 与 `GatewayModule`）：
     ```bash
     mvn clean package -DskipTests
     # 上传 AuthModule.jar、GatewayModule.jar 并重启服务
     ```
   - Nginx：将更新后的 `ezupwork.cn.conf` / `nginx-ez.conf` 合并入现网配置后执行 `sudo nginx -t && sudo systemctl reload nginx`。
3. **Cloudflare 控制台核对（3 项）**：
   - **Turnstile**：进入 Cloudflare Dashboard → **Turnstile** → 核对正式 Site Key `0x4AAAAAAGwv9IQVvq6cLBYa` 的 **Hostname Management** 已包含当前线上访问域名（如 `ezupwork.l2.ink`、`ezupwork.cn`），且后端 `deploy/.env` 中的 `TURNSTILE_SECRET` 为对应的正式 Secret Key（不是 `1x0000...AA`）。
   - **Cache Rules**：在 **Caching → Cache Rules** 为路径前缀 `/gw/`（即 `URI Path starts with /gw/`）配置 **Bypass cache**，彻底避免静态后缀头像/图片接口或 401 错误被边缘缓存。
   - **SSL/TLS 与规范域名**：开启 **Always Use HTTPS**，并将非主域名（如 `www.` 或旧域名）301 跳转到唯一主域名，避免不同 `origin` 导致浏览器 `localStorage` 彼此隔离。

### 5.2 线上验收清单

1. **验证 Bug 1（Cloudflare Turnstile 恢复正式态）**：
   - 无痕窗口打开线上登录页，填写账号密码与图形码后滑动提交，弹出「登录安全验证」。
   - 确认 Turnstile 正常验证且**不再出现「仅用于测试。如果看到，请向站点所有者报告」红框**。
   - 打开浏览器 DevTools → Network，确认加载的 `request-*.js` 中不再包含 `1x00000000000000000000AA` 回落逻辑，且无 `.js.map` 文件暴露。
2. **验证 Bug 2（30 天登录态持久生效）**：
   - 保持登录页默认的「记住我（30 天免登录）」勾选状态完成登录。
   - 在 DevTools → Application → **Local Storage** 中确认写入了 `ez-auth`，且其中的 `exp` 约为当前时间 + **30 天**（约 `2592000000` 毫秒后）；`Session Storage` 中无 `ez-auth`。
   - 完全关闭当前标签页与浏览器后重新打开网站（访问 `/practice`、`/user`、`/ai`），确认**直接保持已登录状态，不再跳转登录页**。
   - 测试公共设备场景：退出后取消勾选「记住我」重新登录，确认仅写入 `sessionStorage`，关闭标签页后自动失效。
   - 使用 `curl -i https://你的域名/gw/user/profile`（不带 Token）检查网关返回 401 时响应头包含 `Cache-Control: no-store` 与 `Vary: Authorization`。

---

## 六、线上执行与实测记录（2026-12-24）

已在生产服务器（`103.236.98.145`）完成 Nacos 核查更新与后端新 JAR 包部署验证：

1. **Nacos 核查与修正**：
   - 登录线上 Nacos（`DEFAULT_GROUP`，`public` 命名空间，共 6 份配置）发现 `common-jwt.yaml` 中原配置为 `expiration: 7200000`（2 小时），与启动日志 `过期时间：7200000ms` 吻合。
   - 在保留原 `secret` 不变的前提下，将 `common-jwt.yaml` 的 `expiration` 更新为 `2592000000`（30 天）并二次回读确认生效。
2. **后端 JAR 重新打包、备份与部署**：
   - 本地使用 JDK 21 重新执行 `mvn -pl CommonJwt,AuthModule,GatewayModule -am clean package -DskipTests` 产出最新 `AuthModule.jar`（73,214,345 bytes）与 `GatewayModule.jar`（51,201,138 bytes）；未覆盖含本地未提交开发的 `PracticeModule.jar`。
   - 备份线上旧包为 `/opt/ez-practice/jars/AuthModule.jar.bak.20261224` 与 `GatewayModule.jar.bak.20261224`，校验新包 ZIP 完整性后原子替换，并通过 `/opt/ez-practice/restart.sh auth gateway` 完成 systemd 重启。
3. **线上运行状态与接口实测结果**：
   - 全部 5 个微服务均为 `RUNNING`：`AuthModule(8103)`、`UserModule(8101)`、`PracticeModule(8102)`、`AIModule(8105)`、`GatewayModule(8100)`。
   - 启动日志确认双方已按 30 天初始化：
     - `AuthModuleServer`：`✅ JWT 工具类初始化成功，过期时间：2592000000ms`
     - `GatewayModule`：`✅ JWT 工具类初始化成功，过期时间：2592000000ms`
   - 网关冒烟实测：
     - `GET http://127.0.0.1:8100/user/profile`（无 Token）→ `HTTP/1.1 401 Unauthorized`，含 `Cache-Control: no-store`、`Vary: Authorization`。
     - `GET http://127.0.0.1:8100/auth/user-count` → `HTTP/1.1 200 OK`，返回 `{"code":1,"msg":"success","data":{"count":10}}`，含 `Cache-Control: no-cache, no-store, max-age=0, must-revalidate`。
     - `GET http://127.0.0.1:8100/auth/captcha` → `HTTP/1.1 200 OK`，响应头含 `Cache-Control: no-cache, no-store, max-age=0, must-revalidate`。
4. **线上前端与 Turnstile 顺带核查**：
   - 线上 `/opt/ez-practice/frontend/dist/index.html` 已指向新构建的 `assets/request-BlTj9tfu.js`（已确认命中正式 Site Key `0x4AAAAAAGwv9IQVvq6cLBYa` 且测试密钥回落为 `0`）；目录内仍残留此前旧版覆盖留下的 67 个 `.map` 文件，后续可按需执行 `rm -f /opt/ez-practice/frontend/dist/assets/*.map` 清理。
   - 线上 `/opt/ez-practice/deploy/.env` 尚未配置 `TURNSTILE_SECRET`（当前 `strict=false` 兼容放行不影响登录；如需启用后端 `siteverify` 强验签，可在 `deploy/.env` 中补充 `TURNSTILE_SECRET` 后执行 `/opt/ez-practice/restart.sh auth`）。

