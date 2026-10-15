# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

黑马点评(hm-dianping)后端,单体版 Spring Boot 项目。

> 注:本仓库曾经并存过一套微服务拆分试验代码(`blog-service`、`common-service` 等 7 个 `com.hmtt.*` 模块,Spring Boot 4.1.0 / JDK 17),已经删除,只保留单体版。它的历史仍在上层仓库的初始提交 `2c243dd` 里,需要时可 `git show` 查阅。

## 常用命令

```bash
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

### 优惠券秒杀:Redis 预扣 + Stream 异步下单

`VoucherOrderServiceImpl`:

1. `seckillVoucher` 执行 `resources/sekKillVoucher.lua`(原子校验库存 + 一人一单,返回 1 已售罄 / 2 重复下单),成功则把订单写进 Redis Stream `stream.orders`,**立即返回订单号**。
2. `@PostConstruct` 启动单线程 `voucherOrderHandler`,以消费组 `g1`/消费者 `c1` 阻塞读流,调 `handleVoucherOrder` 落库;异常走 `handlePendingOrder` 处理 pending 列表。
3. `handleVoucherOrder` 用 Redisson 锁 `lock:order:{userId}` 防重复下单,再通过 **`proxy`**(`@Resource` 注入的自身代理)调 `createVoucherOrder` —— 因为下单在子线程执行,直接 `this` 调用会丢 Spring 事务。**这个 self-injection 是刻意为之,不要"优化"掉。**
4. `createVoucherOrder` 用 MySQL 乐观锁扣库存(`stock = stock - 1 ... > 0`)+ 再查一次一人一单兜底。

类里保留了注释掉的旧实现(含 `AopContext.currentProxy()` 写法),属于演进记录,可参考。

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
