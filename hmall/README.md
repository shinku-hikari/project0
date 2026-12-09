# hmall 后端源码

黑马商城（hmall）的 Spring Cloud Alibaba 微服务后端，整理自本地开发项目。

本仓库只保留后端源码：已移除旧单体 `hm-service`、预构建 jar、构建产物、日志、前端静态页、部署脚本和个人面试资料。原配置文件中的明文密码已替换为环境变量，密钥库 `hmall.jks` 没有提交。

## 模块

| 模块 | 端口 | 职责 |
|---|---:|---|
| `hm-gateway` | 8080 | 统一入口、JWT 鉴权、动态路由 |
| `item-service` | 8081 | 商品、库存、ES 搜索、Redis 缓存 |
| `cart-service` | 8083 | 购物车 |
| `user-service` | 8084 | 登录、余额扣减 |
| `trade-service` | 8085 | 订单、支付状态消费、对账 |
| `pay-service` | 8086 | 支付单、余额支付、Outbox |
| `hm-common` | — | 公共配置、工具、异常、拦截器、指标 |
| `hm-api` | — | Feign 客户端、跨服务 DTO、降级工厂 |

## 技术栈

JDK 11、Maven、Spring Boot 2.7.12、Spring Cloud 2021.0.3、Spring Cloud Alibaba 2021.0.4.0、MyBatis-Plus、Nacos、OpenFeign、Gateway、Sentinel、Seata、RabbitMQ、Redis Cluster、Caffeine、Redisson、Elasticsearch 7.12、MySQL 8。

## 构建与运行

```bash
cd backend
mvn clean install -DskipTests

# 先安装公共模块，再运行单个服务
mvn -pl hm-common,hm-api -am install -DskipTests
mvn -pl item-service spring-boot:run
```

## 必需的环境变量

| 变量 | 用途 |
|---|---|
| `HM_DB_HOST` | MySQL 主机地址 |
| `HM_DB_USERNAME` | MySQL 用户名，默认 `root` |
| `HM_DB_PASSWORD` | MySQL 密码 |
| `HM_JWT_PASSWORD` | JWT 密钥库密码 |

Spring Boot 的配置引用写法见各服务的 `application.yaml` / `application.yml`。

## 启动前还需要准备

1. 自行生成或放置 `hmall.jks`。代码默认从 classpath 读取 `hmall.jks`，使用别名 `hmall`，需要分别放到 `hm-gateway` 和 `user-service` 的 `src/main/resources` 下，或修改 `hm.jwt.location`。
2. 准备 Nacos 配置。各服务的 `bootstrap.yaml` 会从 Nacos 拉取 `shared-jdbc.yaml`、`shared-log.yaml`、`shared-swagger.yaml`、`shared-seata.yaml`、`mq-config.yaml` 等共享配置，仓库中没有这些内容。
3. 准备好 MySQL、Redis、RabbitMQ、Elasticsearch、Seata 等中间件，并按需修改配置中的地址。

## 安全说明

- 仓库不包含任何真实密码、私钥或密钥库。
- `application-local.yaml`、`application-dev.yaml`、`*.jks` 已加入 `.gitignore`。
- 如果要在本地使用原配置，请通过环境变量或本地未跟踪文件提供敏感值，不要直接提交。
