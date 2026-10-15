local voucherId=ARGV[1]
local userId=ARGV[2]
local orderId=ARGV[3]
local stockKey="seckill:stock:"..voucherId --用..拼接字符串
local orderKey="seckill:order:"..voucherId
-- ★ [2026-10-15] 新增:库存key不存在时返回3
-- 原写法 tonumber(redis.call('get',stockKey)) 在key不存在时得到nil,与数字比较会直接报错
if (redis.call('exists',stockKey)==0) then
    return 3
end
if (tonumber(redis.call('get',stockKey))<=0) then
    return 1
end
    if (redis.call("sismember",orderKey,userId)==1) then
        return 2
    end
redis.call('incrby',stockKey,-1)
redis.call('sadd',orderKey,userId)
--与VoucherOrder相对应,方便后续拷贝
redis.call('xadd',"stream.orders","*","userId",userId,
        "voucherId",voucherId,"id",orderId)
return 0
