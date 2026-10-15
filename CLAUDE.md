# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 一、这个仓库里有两套代码,先分清

`backend/` 下并存两套**互不兼容**的实现,改动前必须先确认你要动哪一套:

| | 单体版(可运行) | 微服务骨架(未完成) |
|---|---|---|
| 位置 | `src/`(根目录直下) | `blog-service/`、`shop-service/`、`user-service/`、`voucher-service/`、`follow-service/`、`upload-service/`、`common-service/` |
| 包名 | `com.hmdp` | `com.hmtt.<模块名>` |
| 构建 | 根 `pom.xml`(groupId `com.hmdp`) | 每个服务**各自独立**的 `pom.xml`(groupId `com.hmtt`) |
| Spring Boot | 2.3.12 | 4.1.0 |
| JDK | 8 | 17 |
| 配置 | `src/main/resources/application.yaml`,完整 | 各自 `application.properties`,**只有 `spring.application.name`** |
| 状态 | 功能完整 | 只搬迁了 controller/service/mapper,无数据源、无端口、无注册中心、无服务间调用(无 Feign/RestTemplate/Gateway) |

要点:

- **根 `pom.xml` 没有 `<modules>` 声明**,不聚合那 7 个服务目录。因此在 `backend/` 根目录执行 `mvn` 只会构建单体版。
- 微服务版要单独进目录构建,且必须先安装公共库:`cd common-service && mvn install`,再到各服务目录 `mvn spring-boot:run`。
- 微服务版目前**跑不起来**(缺数据源/端口配置),不要误以为是配置漏读。
- 两边业务代码高度重复。改业务逻辑时若需要同时改微服务版,注意 `com.hmdp` → `com.hmtt.<模块>` 的包名与跨模块 import 差异(`common-service` 中的 `Result`、`UserHolder`、`SystemConstants`、`RedisConstant` 等被其他服务以 `com.hmtt.commonservice.*` 引用)。

## 二、常用命令(在 `backend/` 下执行)

```bash
# 构建单体版
mvn clean package -DskipTests

# 启动单体版(端口 8081)
mvn spring-boot:run

# 跑全部测试
mvn test

# 跑单个测试类 / 单个方法
mvn test -Dtest=HmDianPingApplicationTests
mvn test -Dtest=HmDianPingApplicationTests#contextLoads
```

微服务版(以 blog 为例):

```bash
cd common-service && mvn clean install    # 其他服务依赖它,必须先装
cd ../blog-service && mvn spring-boot:run
```

## 三、单体版架构(`src/main/java/com/hmdp/`)

标准 MyBatis-Plus 分层:`controller` → `service`(`I*Service` 接口 + `impl/` 实现)→ `mapper` → `entity`,DTO 在 `dto/`。`Result` 是所有接口的统一返回体(`success` / `errorMsg` / `data`),前端据此判断成败。

### 登录态:两个拦截器串联

`config/MvcConfig` 注册了两个拦截器,顺序不能颠倒:

1. `RefreshTokenInterceptor`(order 0,拦所有请求)—— 从请求头 `authorization` 取 token,查 Redis `login:token:*`,命中则续期并写入 `UserHolder`(ThreadLocal);未命中直接放行。
2. `LoginInterceptor`(order 1)—— 检查 `UserHolder` 是否有用户,没有就返回 401。`MvcConfig` 里用 `excludePathPatterns` 列出免登录白名单(`/user/code`、`/user/login`、`/shop/**`、`/voucher/**`、`/shop-type/**`、`/upload/**`、`/blog/hot`)。**新增免登录接口要在这里加。**

业务代码统一通过 `utils/UserHolder.getUser()` 取当前用户,不在 controller 里手动解析 token。

### 商铺缓存:三种策略并存,按需选择

`ShopServiceImpl` 里保留了同一功能的多种实现(教学性质,方法上多以注释标注):

- `queryByIdWithLock` —— 缓存击穿用**互斥锁**(`lock`/`unlock` 手写 Lua 版分布式锁,见 `utils/RedisLock`)。
- `queryByIdWithLogic` —— 缓存击穿用**逻辑过期**,配合 `utils/cacheclient.RedisQueryByIdWithLogic`,线程池 `Cache_REBUILD_EXECUTOR` 异步重建;缓存值包装为 `entity/RedisData`(带 `expireTime`)。
- `queryById` —— 当前对外入口(其余两个被调用/注释切换)。
- 缓存穿透统一用**空值缓存**(`CACHE_EMPTY_KEY`,短 TTL)。

改缓存相关逻辑时先看清当前哪个入口是活的,不要盲目改被注释的分支。

### 优惠券秒杀:Redis 预扣 + Stream 异步下单

`VoucherOrderServiceImpl`:

1. `seckillVoucher` 执行 `resources/sekKillVoucher.lua`(Lua 原子校验库存 + 一人一单,返回 1 已售罄 / 2 重复下单),成功则把订单写入 Redis Stream `stream.orders` 并**立即返回订单号**。
2. `@PostConstruct` 启动单线程 `voucherOrderHandler`,以消费组 `g1`/消费者 `c1` 阻塞读取 Stream,调 `handleVoucherOrder` 落库,失败走 `handlePendingOrder`(处理 pending 列表)。
3. `handleVoucherOrder` 用 Redisson 锁 `lock:order:{userId}` 防重复下单,再通过 **`proxy`**(`@Resource` 注入自身代理)调 `createVoucherOrder` —— 因为下单在子线程中执行,直接 `this` 调用会丢失 Spring 事务。**这个 self-injection 模式是刻意为之,不要"优化"掉。**
4. `createVoucherOrder` 用 MySQL 乐观锁扣库存(`stock = stock - 1 ... > 0`)+ 再查一次一人一单兜底。

方法里保留了注释掉的旧版实现(含基于 `AopContext.currentProxy()` 的写法),属于演进记录,可按需参考。

### 其他业务

- **附近商铺**:`SHOP_GEO_KEY` + Redis GEO(`queryShopByType` 支持 `x`/`y` 坐标参数)。
- **点赞 / 关注 feed**:点赞用 `blog:liked:` + ZSET;关注推送用 `feed:` + ZSET 滚动分页(`ScrollResult`)。
- **全局 ID**:`utils/RedisIdWorker`,基于 Redis 自增 + 时间戳。
- **全局异常**:`config/WebExceptionAdvice` 统一兜底。

## 四、配置与本地环境

`src/main/resources/application.yaml` 里的凭据是**硬编码**的(数据库密码、Redis 密码),提交前注意:

- MySQL:`127.0.0.1:3306`,库名 **`toutiao`**(注意:建表脚本却叫 `db/hmdp.sql`,库名对不上,首次搭建需自行确认)。
- Redis:`127.0.0.1:6379`(虚拟机地址,不是 localhost),带密码。
- 静态资源/上传:见 `utils/SystemConstants`。

初始化数据库:`db/hmdp.sql`。

**图片上传目录对不上**:`SystemConstants.IMAGE_UPLOAD_DIR` 硬编码为 `D:\nginx\nginx-toutiao\html\hmdp\imgs`,与本仓库 `frontend/html/hmdp/imgs` **不是同一路径**。想让上传的图片被前端访问到,要么改这个常量,要么保证部署时 nginx 根目录就是它指向的位置。

## 五、容易踩的坑

- **常量类有两个,包名极易混**:`com.hmdp.Constant.RedisConstant`(大写 C,放 `CACHE_EMPTY_KEY`、`CACHE_SHOP_LOGIC_KEY` 等)与 `com.hmdp.utils.RedisConstants`(小写 s,放 `CACHE_SHOP_KEY`、`LOCK_SHOP_KEY`、`LOGIN_*` 等)。加常量前先确认放哪个。
- `shop-service` 下存在重复文件 `mapper/controller/ShopController.java`、`mapper/controller/ShopTypeController.java`,内容与 `controller/` 下同名文件一致,仅 `package` 声明不同 —— 属于误建目录,改代码时注意别改错那份。
- `VoucherMapper.xml` 与 `sekKillVoucher.lua`、`unlock.lua` 在 `resources/` 下,MyBatis-Plus 自定义 SQL 走 XML。
- 图片上传走**本地磁盘**,不是 OSS:`UploadController` 按 UUID 的 hashCode 取低两位十六进制做两级目录(`/blogs/{d1}/{d2}/`),根目录由 `utils/SystemConstants.IMAGE_UPLOAD_DIR` 决定;删除接口是 `GET /upload/blog/delete?name=`。
- **微服务迁移只做了一半,6 个业务模块里 4 个编译不过**:
  - 已完成 —— `blog-service`、`follow-service` 的 import 已改成 `com.hmtt.commonservice.*`;
  - 未完成 —— `shop-service`、`user-service`、`voucher-service`、`upload-service` 仍 import 旧包名 `com.hmdp.*`(合计 70+ 处),而依赖实际来自 `common-service`,所以编译失败。
  - 迁移单个模块时的映射规则要分清:`com.hmdp.entity/dto/utils.` → `com.hmtt.commonservice.`(公共类);`com.hmdp.service.I*Service`、`com.hmdp.mapper.*` → **本模块**的 `com.hmtt.<模块>.service/mapper.*`,不能一律替换成 commonservice。
