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

Spring Boot 2.3.12 / JDK 1.8 / MyBatis-Plus 3.4.3 / Spring Data Redis + Lettuce / Redisson 3.13.6 / Hutool 5.7.17。

`src/main/resources/application.yaml` 里的凭据是**硬编码**的:

- MySQL:`127.0.0.1:3306`,库名 **`toutiao`**(注意:建表脚本却叫 `db/hmdp.sql`,库名对不上,首次搭建需自行确认)。
- Redis:`127.0.0.1:6379`(虚拟机地址,不是 localhost),带密码。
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

### 商铺缓存:三种策略并存

`ShopServiceImpl` 里保留了同一功能的多种实现(教学性质,方法上多有注释标注):

- `queryByIdWithLock` —— 缓存击穿用**互斥锁**,`lock()`/`unlock()` 是手写 Lua 版分布式锁(见 `utils/RedisLock`)。
- `queryByIdWithLogic` —— 缓存击穿用**逻辑过期**,配合 `utils/cacheclient.RedisQueryByIdWithLogic`,线程池 `Cache_REBUILD_EXECUTOR` 异步重建;缓存值包装成 `entity/RedisData`(带 `expireTime`)。
- `queryById` —— 当前对外入口。
- 缓存穿透统一用**空值缓存**(`CACHE_EMPTY_KEY`,短 TTL)。

改缓存逻辑前先确认当前哪个入口是活的,不要盲目改被注释掉的分支。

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
