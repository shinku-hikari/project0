-- 秒杀订单唯一约束
--
-- 背景:原先幂等只靠 Redis 的 seckill:order:{voucherId} 集合兜底,
--       数据库层没有任何约束。一旦 Redis 数据丢失或出现并发缺口,
--       同一用户对同一张券可能落下多单。这里补上数据库层的最后一道防线。
--
-- 执行前务必先检查是否已有重复数据,否则加索引会失败:
--
--   SELECT user_id, voucher_id, COUNT(*) AS cnt
--   FROM tb_voucher_order
--   GROUP BY user_id, voucher_id
--   HAVING cnt > 1;
--
-- 若有重复,先人工清理再执行本脚本。

ALTER TABLE `tb_voucher_order`
    ADD UNIQUE KEY `uk_user_voucher` (`user_id`, `voucher_id`);
