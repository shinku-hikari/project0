# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

黑马点评(hm-dianping)后端,单体版 Spring Boot 项目。

> 注:本仓库曾经并存过一套微服务拆分试验代码(`blog-service`、`common-service` 等 7 个 `com.hmtt.*` 模块,Spring Boot 4.1.0 / JDK 17),已经删除,只保留单体版。它的历史仍在上层仓库的初始提交 `2c243dd` 里,需要时可 `git show` 查阅。

## ⚠️ 改动完成后必做

**每次总结性的代码修改完成并提交后,必须更新项目根目录的 `../CHANGELOG.md`。**

在「变更记录」标题**下方**追加一节(**最新的一条放在最上面**),每节包含:日期 · 类型 · 提交哈希 · 影响范围 · 问题 · 改动 · 验证证据。文件末尾附有模板,可直接复制。

- 修改位置**粗略描述**即可(方法名 / 模块名),不必精确到行号
- 关键改动点用 **`★ [YYYY-MM-DD] 说明`** 记号标在**具体改动处**(方法级),不要堆在类上;`grep "★"` 可汇总全部
- 小改动(改注释、修错别字)无需记录

**注释规范**(与改动记录是两回事,不要混):

- **类注释**只写职责:这个类做什么、对外提供哪些方法。**不写改动历史**
- **方法注释**写用途;若用到不常见的 API,注明**怎么用、为什么这么用**
- 改动历史一律进 `CHANGELOG.md`,不往注释里塞

## 常用命令

⚠️ **必须用 JDK 8 编译**。本机默认 `JAVA_HOME` 指向 JDK 21,而 Spring Boot 2.3.12 带的 Lombok 1.18.12 在 JDK 21 上会抛 `NoSuchFieldError: Class com.sun.tools.javac.tree.JCTree$JCImport does not have member field 'qualid'`。可用的 JDK 8 在 `C:\Users\20972\.jdks\corretto-1.8.0_492`:

```bash
export JAVA_HOME="C:/Users/20972/.jdks/corretto-1.8.0_492"

mvn clean package -DskipTests    # 构建
mvn spring-boot:run              # 启动(端口 8081)
mvn test                         # 跑全部测试

mvn test -Dtest=HmDianPingApplicationTests
mvn test -Dtest=HmDianPingApplicationTests#contextLoads   # 单个方法
```

## 技术栈与配置

Spring Boot 2.3.12 / JDK 1.8 / MyBatis-Plus 3.4.3 / Spring Data Redis + Lettuce / Redisson 3.13.6 / Hutool 5.7.17 / Caffeine 2.9.3(L1 本地缓存)。

⚠️ Caffeine 必须停在 **2.9.x**:3.x 起要求 JDK 11。

`src/main/resources/application.yaml` 的数据库/Redis 凭据通过环境变量提供,仓库不保存明文密码:

- MySQL:`127.0.0.1:3306`,库名 **`toutiao`**(注意:建表脚本却叫 `db/hmdp.sql`,库名对不上,首次搭建需自行确认)。JDBC URL 带 `allowPublicKeyRetrieval=true`:MySQL 8 默认用 `caching_sha2_password`,不开这个参数会报 `Public Key Retrieval is not allowed`。**该参数只适合本地开发**,生产开启等于允许中间人用假公钥骗取密码。
- Redis:`127.0.0.1:6379`(可用 `REDIS_HOST`/`REDIS_PORT` 覆盖),密码通过 `REDIS_PASSWORD` 提供。
- 启动类 `HmDianPingApplication`,端口 8081。

注意 pom 里 Lettuce/spring-data-redis 被显式提版本(2.6.2 / 6.1.6):这是为了用上 `GeoSearch` 相关 API,升版本前先确认 GEO 功能不受影响。

## 架构

标准 MyBatis-Plus 分层:`controller` → `service`(`I*Service` 接口 + `impl/` 实现)→ `mapper` → `entity`,DTO 在 `dto/`。`dto/Result` 是所有接口的统一返回体(`success` / `errorMsg` / `data`),前端据此判断成败。

### 登录态:两个拦截器串联

`config/MvcConfig` 注册两个拦截器,顺序不能颠倒:

1. `RefreshTokenInterceptor`(order 0,拦所有请求)—— 从请求头 `authorization` 取 token,查 Redis `login:token:*`,命中则续期并把用户写入 `UserHolder`(ThreadLocal);未命中直接放行。
2. `LoginInterceptor`(order 1)—— 检查 `UserHolder` 是否有用户,没有就返回 401。

免登录白名单写在 `MvcConfig` 的 `excludePathPatterns`(`/user/code`、`/user/login`、`/shop/**`、`/voucher/**`、`/shop-type/**`、`/upload/**`、`/blog/hot`),**新增免登录接口要在这里加**。

业务代码统一用 `utils/UserHolder.getUser()` 取当前用户,不在 controller 里手动解析 token。

### 商铺缓存:L1 Caffeine + L2 Redis 三级链路

`ShopServiceImpl.queryById` 走 **L1 本地 Caffeine → L2 Redis → MySQL**:

| 层 | 位置 | 说明 |
|:---|:---|:---|
| L1 | `cache/LocalCacheManager` | 进程内 Caffeine,读写不产生网络开销;值包装成 `cache/LocalCacheEntry`(业务值 + 逻辑过期时间) |
| L2 | Redis `cache:shop:logic:{id}` | String 存 `RedisData` 的 JSON;Hutool 把 `expireTime` 序列化成**毫秒时间戳**,不是可读日期 |
| L3 | MySQL | 回源 |

**三道防护**:`cache:empty:{id}` 空值缓存防穿透;L2 **逻辑过期**防击穿(命中但已过期时仍返回旧值,由 `Cache_REBUILD_EXECUTOR` 后台重建,请求不阻塞);过期时长带随机抖动防雪崩。

**L1 也必须带逻辑过期时间** —— 它挡在 L2 前面。若 L1 只判断「有没有」,那么只要它没被 Caffeine 淘汰,请求就永远走不到 L2,也就永远发现不了数据已逻辑过期,后台重建根本不会触发。

**多实例一致性靠广播**:L1 分散在各实例 JVM 内,Redis 删不掉。`updateShopById` 的顺序固定为「写库 → 删 L2 → `PUBLISH cache:invalidate`」,各实例的 `CacheInvalidationListener` 收到后清自己的 L1;L1 自身的 5 分钟 TTL 是广播丢失时的兜底。**顺序不可颠倒**,反了会把旧值重新灌回缓存。

> ⚠️ `queryById` 返回的 `Shop` 与 L1 中存的是**同一个对象引用**,调用方只读,不要 set 它的字段。

`config/CacheConfig` 里为什么自己声明 `RedisMessageListenerContainer`:Spring Boot 2.3 的 `RedisAutoConfiguration` 只自动配置了 `RedisTemplate` / `StringRedisTemplate`,**不含订阅容器**。要加缓存失效频道在这里改 `ChannelTopic`。

`ShopServiceImpl` 下半部分保留了两代旧实现(`queryByIdWithLock` 互斥锁、`queryByIdWithLogic` Hash 版逻辑过期)以及 `utils/cacheclient`,**都不在调用链上**,仅作对照。注意旧 `lock(String)` 拼出的锁 key 与新的 `tryLock(Long)` 不是同一把,互不影响。改缓存逻辑只需看上半部分。

### 优惠券秒杀:Lua 预扣 + Stream 异步落库

链路职责分离,投递与落库是两半:

**投递侧** —— `VoucherOrderServiceImpl.seckillVoucher` 执行 `resources/sekKillVoucher.lua`,一次原子完成「校验库存 + 一人一单 + 扣减 + 投递消息」,**立即返回订单号**(毫秒级响应)。
脚本返回码:`0` 成功 / `1` 已售罄 / `2` 重复下单 / `3` 库存 key 不存在(活动未预热)。库存 key 是 `seckill:stock:{voucherId}`,由 `VoucherServiceImpl.addSeckillVoucher` 创建秒杀券时写入。

**消费侧** —— `SeckillOrderConsumer`,独立组件单线程消费 `stream.orders`(消费组 `g1` / 消费者 `c1`),异步落库。

**核心:消费必须两阶段**,这是 Redis `XREADGROUP` 的 ID 语义决定的:

| ID 取值 | 含义 |
|---|---|
| `>`(`ReadOffset.lastConsumed()`) | 读**从未投递过的新消息** |
| 其他任何值(含 `0`) | 读**本消费者自己的 PEL**(已投递但未 ACK 的消息) |

所以 `SeckillOrderConsumer` 先执行 `drainPending()`(ID 用 `0`,清空 PEL,处理崩溃遗留),再进入 `readNewMessages()`(ID 用 `>`)。
**只用 `0` 会永远读不到新消息;只用 `>` 则崩溃前的消息会永久滞留在 PEL 里没人管。** 这一点历史上出过真实 bug(订单永远不落库),详见 git 提交 `edd0270`。

**失败处理策略**:业务性拒绝(库存不足、重复下单)属确定性结果,重试无意义 → 直接 ACK;系统异常(数据库不可用等)→ 不 ACK,留待下轮重试,投递次数达 `SECKILL_MAX_DELIVERY`(3 次)后转入死信队列 `stream.orders.dlq`,避免一条坏消息堵死整个队列。

**事务为何生效**:落库方法 `createVoucherOrder` 上的 `@Transactional` 能起作用,是因为消费者是**通过注入的 `IVoucherOrderService` 接口(Spring 代理)**调用的,而不是同类内部 `this` 调用。早期版本因此才需要自注入代理那套写法。

**数据库侧幂等兜底**:`tb_voucher_order` 上的唯一索引 `uk_user_voucher(user_id, voucher_id)`,脚本单独放在 `resources/db/V2__voucher_order_unique_index.sql`(不在主建表脚本里,需手动执行)。

`VoucherOrderServiceImpl` 底部保留了三代秒杀实现的历史注释(悲观锁 → Redisson 锁 + `AopContext.currentProxy()` → 当前方案),属演进记录,可参考。

### 其他业务

- **附近商铺**:`SHOP_GEO_KEY` + Redis GEO(`queryShopByType` 支持 `x`/`y` 坐标)。
- **点赞 / 关注 feed**:点赞用 `blog:liked:` + ZSET;关注推送用 `feed:` + ZSET 滚动分页(`dto/ScrollResult`)。
- **全局 ID**:`utils/RedisIdWorker`,基于 Redis 自增 + 时间戳。
- **图片上传**:走本地磁盘,不是 OSS。`UploadController` 按 UUID 的 hashCode 取低两位十六进制做两级目录(`/blogs/{d1}/{d2}/`);删除接口是 `GET /upload/blog/delete?name=`。
- **全局异常**:`config/WebExceptionAdvice` 统一兜底。

## 与前端联调

前端是 Nginx 托管的静态站点(`../frontend/`,监听 **8080**),`/api` 反向代理到本服务的 **8081**,并用 `rewrite /api(/.*) $1 break` 剥掉 `/api` 前缀。所以前端页面里的请求路径(`/shop/list`、`/blog/hot` 等)与后端 `@RequestMapping` 一一对应,后端不要额外加 `/api` 前缀。

## 容易踩的坑

- **常量类有两个,包名极易混**:`com.hmdp.Constant.RedisConstant`(大写 C,放 `CACHE_EMPTY_KEY`、`CACHE_SHOP_LOGIC_KEY`、`SECKILL_ORDER_KEY` 等)与 `com.hmdp.utils.RedisConstants`(小写 s,放 `CACHE_SHOP_KEY`、`LOCK_SHOP_KEY`、`LOGIN_*` 等)。加常量前先确认放哪个。
- **图片上传目录对不上**:`utils/SystemConstants.IMAGE_UPLOAD_DIR` 硬编码为 `D:\nginx\nginx-toutiao\html\hmdp\imgs`,与本仓库 `frontend/html/hmdp/imgs` **不是同一路径**。想让上传的图片能被前端访问到,要么改这个常量,要么保证部署时 nginx 根目录就是它指向的位置。
- 自定义 SQL 在 `resources/mapper/VoucherMapper.xml`;Lua 脚本 `sekKillVoucher.lua`、`unlock.lua` 在 `resources/` 下。

---

## 【临时】面试资料整理任务(本节生效期间优先于上文)

目标:读代码,为 Java 后端实习面试整理资料。**整理完成后删除本节。**

### 规则
- 只读代码。不修改任何源码、配置、SQL、pom;只允许在 `docs/interview/` 下新建文件
- 本任务不是代码修改,**不要提交 git,不要更新 `../CHANGELOG.md`**,上文"改动完成后必做"在本任务中不适用
- 每条结论必须标注代码位置(文件路径 + 类名/方法名,尽量带行号)
- 找不到代码证据的内容写"[待确认]",不要推测,不要用常见做法补全
- 上文 CLAUDE.md 的描述只当线索,**以代码现状为准**;若两者不一致,指出差异
- git 仓库在上一层目录,查历史请在 `..` 下用 `git log` / `git show`(单体版的修复提交如 `edd0270`)
- 区分"教程原有"与"我后来改动/新增"的部分;无法判断就标"[待确认]"
- 输出中文 Markdown,统一放 `docs/interview/`
- 不确定时,列出你查过哪些文件、为什么没找到