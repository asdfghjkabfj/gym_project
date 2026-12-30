# 练域 GymAI · 线上健身房微服务系统

私教约课 + 健身餐 / 补剂商城 + 训练计划，配 PC 店长后台与移动端会员 H5，基于 Spring Cloud Alibaba 的线上健身房微服务系统。

## 一、模块与端口

| 模块 | 端口 | 服务名 | 职责 |
|---|---|---|---|
| gym-gateway | 7000 | gym-gateway | 唯一入口、路由转发、跨域、Sentinel 限流 |
| gym-member | 8071 | service-member | 会员、会员卡（权益/次数）、钱包余额与流水 |
| gym-course | 8081 | service-course | 课程、教练、排课、名额 |
| gym-shop | 8082 | service-shop | 商品（健身餐/补剂/装备）、库存 |
| gym-order | 8091 | service-order | 约课、订餐、订单、钱包支付与退款（Seata 发起方） |
| gym-training | 8083 | service-training | 训练模块：训练计划库、动作库、会员选择/更换训练计划 |
| gym-common | — | — | Result / PageResult / 异常 / 跨服务 DTO |
| gym-admin | 8088 | — | PC 后台页面（纯静态，原始 JS） |
| gym-mobile | 8089 | — | 移动端 H5（纯静态，原始 JS） |

依赖中间件：Nacos 8848、MySQL 3306、Seata TC 9091（控制台 7091）、Sentinel 控制台 8080。

## 二、启动顺序

1. Nacos、MySQL、Redis、Seata TC 先起（Seata 用 JDK8 运行 `seata-server.bat`；Redis 运行 `redis-server.exe`，`start-all.ps1` 会自动拉起）。
2. 根目录 `mvn package -DskipTests`（或 IDEA 里 Maven 打包）。
3. `.\start-all.ps1` 一键拉起五个服务 + 两个前端页面，并打印端口检查。
4. 浏览器打开：
   - PC 后台 http://localhost:8088
   - 移动端 http://localhost:8089
   - Sentinel 控制台 http://localhost:8080（sentinel / sentinel）

示例账号：`13800000001 / 123456`（张伟，**店长 ADMIN**，能进 PC 后台）；`13800000002 / 123456`（李娜，普通会员，只能进移动端）。

## 三、核心功能与验证

**1. 分布式事务的回滚（核心）**

```
POST http://localhost:7000/api/order/booking?memberId=1&scheduleId=1&fail=true
```

返回 500「模拟异常」。然后查库：排课名额仍是 0、卡次数仍是 10、booking 没有记录 —— 三个库一起退。
把 `@GlobalTransactional` 注释掉再跑，就会看到名额 +1、次数 -1、预约没生成，这就是没有分布式事务的乱账。

**2. 钱包余额支付（跨库扣钱 + 流水留痕）**

余额挂在会员身上（`member.balance`），办卡、约课、买商品都从这一笔钱扣，每次扣/退都在 `wallet_log` 落一条流水。

```
POST /api/order/submit?memberId=1&productId=1&num=2   → 生成待支付订单
POST /api/order/{订单id}/pay?memberId=1               → 扣钱包余额 + 订单改为已支付 + 写流水
POST /api/order/{订单id}/pay?memberId=1&fail=true     → 扣完钱后异常，余额、流水和订单状态一起回滚
GET  /api/member/1/wallet                              → 看当前余额
GET  /api/member/1/wallet/logs                          → 看余额明细（充值/买卡/消费/退款）
```

余额不足时返回「钱包余额不足，请先充值」，订单仍是待支付。

**3. 网关限流**

连打 `/api/course/list` 超过 5 次/秒会返回 429 和自定义 JSON；登录接口限制 1 次/秒。
规则在 `gym-gateway` 的 `SentinelGatewayConfig` 里，改动后重启生效。

**4. 服务发现 + 统一入口**

所有前端请求只认 7000，服务实例在 Nacos 里注册，用 `lb://服务名` 转发，端口变了前端不用改。

**5. JWT 鉴权 + 网关统一校验 + 角色隔离**

登录接口签发 JWT（HS256，7 天有效，payload 带 userId 和 role），之后每个请求带 `Authorization: Bearer <token>`：

```
# 没有 token，直接 401
GET  http://localhost:7000/api/course/list

# 登录取 token（店长）
POST http://localhost:7000/api/member/login?phone=13800000001&password=123456

# 带 token 正常返回 200
GET  http://localhost:7000/api/course/list        (Authorization: Bearer ...)

# 普通会员的 token 调后台接口，403
GET  http://localhost:7000/api/order/page          (用 13800000002 的 token)
```

要点：鉴权放在网关的 `AuthGlobalFilter`（GlobalFilter，order=-100），五六个服务不用各写一套；验签后把 userId/role 写进 `X-User-Id`、`X-User-Role` 传给下游，**先删客户端自己塞的同名头再写**，否则手写一个 `X-User-Id: 1` 就能冒充店长。下游 Controller 一律以 token 里的身份为准，参数里的 memberId 只在店长代操作时才认。

**6. Redis 缓存 + 下单防重**

- 排课列表缓存 `gym:course:schedules`（60 秒），商品列表缓存 `gym:shop:products:*`（5 分钟）；约课/取消、改库存/上下架时主动删 key，读缓存失败自动降级查库。
- 下单先用 `SETNX gym:order:submit:{memberId}:{productId}` 抢锁（3 秒过期）：连点两次，第二次直接返回「请勿重复提交，稍后再试」。
- 验证：`redis-cli keys "gym:*"`、`ttl gym:course:schedules`。

**7. PC 后台（http://localhost:8088）功能清单**

店长账号 `13800000001 / 123456` 登录后可操作：

- **数据概览**：会员/订单/待支付/预约/在售商品/可约排课，全部现算（用分页接口的 total，不为后台单独加聚合服务）
- **会员管理**：新增（默认密码 123456、角色 MEMBER）、编辑（不动密码和角色）、禁用/恢复（店长账号不可禁用）、查看会员卡、钱包充值
- **课程与排课**：课程模板支持新增/编辑/停用/删除（重名拦下，已有排课的课只能停用），排课表带全部 8 条、「状态」列按当前时间现算（未开放 / 可预约 / 已满 / 已结束）、新增排课（booked 强制从 0 开始）
- **商品管理**：上架、**编辑资料（名称/分类/价格/描述，`PUT /api/shop/product/{id}`）**、改库存、上下架（商品分类：健身餐 / 补剂 / 装备 / 饮品）
- **订单管理**：分页筛选、订单明细、钱包余额支付、取消待支付订单（回库存）、退款（回钱包 + 回库存）、一键清理超时订单；列表直接显示会员昵称
- **预约管理**：分页、取消预约（名额和卡次数一起退回）、一键「标记过期预约」（把上完的预约置为已完成）

普通会员用 `13800000002 / 123456` 登录后台会被拦下，移动端可以正常用。

**8. 移动端（http://localhost:8089）功能清单**

手机尺寸的 H5 页面，零依赖原生 JS，和 PC 后台共用一套网关和 token：

- **登录 / 注册**：注册走 `POST /api/member/register`（网关白名单，不需要 token），手机号唯一 + 密码至少 6 位，角色强制 MEMBER，注册成功直接返回 token，等于注册即登录
- **约课**：首页和课程页都能预约，扣的是自己卡里次数最多的那张；课程页有日期条（今天起 7 天，显示每天的节数），点哪天只看那天的课；「我的预约」按待上课优先排序、标题显示"待上课 N 节"，取消前弹层二次确认
- **商城**：分类筛选、点整行看商品详情（分类/库存/介绍），弹层里可直接下单
- **订单**：列表、点行看明细（商品名/单价/数量/小计）、余额支付、待支付订单取消（回库存）
- **我的**：改昵称（`PUT /api/member/{id}/profile`，只动 nickname）、改密码（`PUT /api/member/{id}/password`，先验原密码、新密码至少 6 位且不能和原来一样）、会员卡次数与余额、退出登录

**9. 越权与状态校验（三个口子都堵上了）**

```
# 拿王强的 token 去取消李娜的订单 → 403 无权取消他人的订单
POST /api/order/10/cancel          (Authorization: 王强的 token)
# 取消别人的预约同样 403；预约/订单不存在时是业务提示，不是 500 兜底
POST /api/order/booking/999/cancel
# 已支付的订单不能取消 → 「只有待支付的订单可以取消」
POST /api/order/{已支付id}/cancel
# 没 token 一律 401（网关拦，轮不到业务代码）
POST /api/order/10/cancel          (不带 Authorization)
```

要点：归属校验放在 Service 里用 token 里的 uid 比对 `order.memberId`，不信任前端传的 memberId；店长（ADMIN）放行，方便后台代操作。取消订单跨了商品库存和订单状态两个库，所以套 `@GlobalTransactional`：回库存成功但改状态失败会一起回滚。

资料接口同理：`PUT /api/member/{id}/profile`、`PUT /api/member/{id}/password` 都走 `checkSelf`，拿王强的 token 改李娜的昵称/密码返回 403；改密码必须先验原密码，否则 token 一泄露就能直接把号锁掉。

**10. 待支付订单超时自动关闭（定时任务）**

问题：下单那一刻库存就扣了，用户一直不付钱，这单会挂在“待支付”，**库存等于被永久占住**。

做法：`gym-order` 里加 `OrderTimeoutTask`（`@Scheduled`，默认每 60 秒扫一次，超时 15 分钟，配置在 `application.yml` 的 `gym.order.*`），扫到 `status=0 且 create_time < now-15min` 的单子，逐单回库存 + 改状态。本地验证不用等 15 分钟：

```
# 店长 token；minutes=0 表示把当前所有待支付单立刻关掉
POST http://localhost:7000/api/order/close-expired?minutes=0
→ 返回关掉了几笔，再调一次是 0（幂等，已取消的不会被二次处理）
```

后台订单页也有「清理超时订单」按钮，可直接点击触发。两个细节值得注意：

- 每单单独提交（`OrderCloser.closeOne` 带 `@GlobalTransactional`），一批里某一单失败只影响这一单，不会把整批回滚；
- Seata 的注解靠 Spring 代理生效，**同类自调用会失效**，所以把“关一单”单独抽成一个 bean 让外层循环调，而不是在 Service 里自己调自己。

实测：下单后商品库存 20→19，调一次 `close-expired` 关闭 1 笔、库存回 20、订单变“已取消”；立刻再调返回 0；普通会员调这个接口是 403。

**11. 禁用账号 / 改密码后旧 token 立即失效（token 版本号）**

问题：JWT 是无状态的，签出去之后服务端改不动它。店长把一个会员禁用（`status=0`），他手里那张还没过期的 token 照样能调接口，要等 7 天自然过期才失效——这是"禁用"功能最大的漏洞。

做法（Redis 存版本号，网关每次比对）：

1. Redis 里存 `gym:member:token:ver:{memberId}`，登录/注册签发 token 时把当前版本号写进 payload 的 `ver` 字段（读不到按 0 算，兼容老 token）；
2. 禁用会员（`status → 0`）或改密码成功时 `INCR` 这个 key；
3. 网关 `AuthGlobalFilter` 解出 token 后读一次 Redis，`token.ver != 当前版本号` 就直接 401「账号状态已变更，请重新登录」。

几个实现细节：

- 网关是 WebFlux，Redis 客户端是阻塞的，所以读取放在 `Schedulers.boundedElastic()` 上，不占用事件循环线程；
- **Redis 读失败要降级放行**（记 warn 日志后按"当前版本"处理），不能因为缓存故障把整个入口拖死——可用性优先于这一层校验；
- 改密码也 bump 版本号，等于"改完密码所有设备重新登录"，属于预期行为；
- 这套方案不用改 JWT 结构、不用引 session，服务端仍然无状态，版本号只在网关查一次。

实测：

```
李娜登录拿 token                                              → 200
李娜 GET /api/order/booking/page                              → 200
店长 PUT /api/member/2/status?status=0                        → 200
李娜用同一张 token 再请求                                      → 401（redis ver 0 → 1）
恢复启用后重新登录，新 token 访问 200，旧 token 依旧 401
李娜改密码（新 token 操作）                                    → 200
改密码后这张 token 再请求                                      → 401（ver → 2）
旧密码登录失败，新密码登录成功
```

**12. 后台商品可编辑（编辑接口为什么不动库存）**

原来 `/product/save` 只会 insert，商品名写错、价格调价都没法改，只能下架重建。现在加 `PUT /api/shop/product/{id}`，只改名称/分类/价格/描述。

关键设计：**编辑接口故意不接收 stock 和 status**。

- 库存有自己的「改库存」入口，走的是"直接设为某值"；
- 如果编辑表单把整条商品（含库存）一起提交，店长打开弹层那一刻的库存就冻结在页面上了——期间有人下单扣了库存，一保存就把库存覆盖回旧值，丢更新；
- 所以拆成三个独立动作：改资料 / 改库存 / 上下架，各自只碰自己的字段。这和 `@Version` 乐观锁解决的是同一类问题，这里用"字段隔离"更简单。

其他处理：服务端校验名称非空、价格 > 0、分类只能是 1~3；改完删掉商品列表缓存（`gym:shop:products:*`），移动端下一次读就是新数据。网关的 `PUT /api/shop/product/**` 本来就是店长专用，新接口自动受保护，不用改鉴权。

实测：店长改商品 1 的名称/价格 → 200，详情读回新值，库存 20、在售状态都没被带着改；普通会员调 → 403；价格传 0 → 「价格必须大于 0」；id 不存在 → 「商品不存在」；改完移动端列表立刻看到新名字（缓存失效生效）。

**13. 密码 BCrypt 加盐哈希（含老数据平滑迁移）**

问题：原来 `member.password` 直接存 `123456`。数据库一旦泄露（导出备份、SQL 注入、连接数据库直接查表），所有人的密码都是明文，而且大家习惯多个网站复用密码，会连带泄露别处。

做法：库里只存 BCrypt 哈希（`$2a$10$...`，60 字符），四个写密码的入口全部改掉：

| 入口 | 处理 |
|---|---|
| 登录 | `PasswordUtil.matches(输入, 库里的值)` 校验，不能拿字符串直接比 |
| 自助注册 | 入库前 `encode` |
| 后台开户（默认密码 123456 / 店长手填） | 入库前 `encode` |
| 改密码 | 旧密码 `matches` 校验，新密码 `encode` 后入库 |

BCrypt 的特点：

- **自带随机盐**：同一个明文每次加密结果都不一样（`123456` 加密五次得到五个不同的串），所以不能用"加密后比字符串"，必须用 `matches`；
- **故意慢**：成本因子 10，单次几十毫秒，登录无感，但暴力破解要多花几个数量级的时间；
- 只引 `spring-security-crypto` 这一个包，**不引** `spring-boot-starter-security`——后者会自动接管所有接口（默认全拦、弹登录框），和"网关统一鉴权"的设计直接冲突。

**老数据怎么迁**：库里现存的 5 个账号原本是明文。`PasswordUtil.matches` 遇到不以 `$2a$/$2b$` 开头的值，就按明文比对；登录成功后再由 `upgradePasswordIfLegacy` 顺手 `encode` 写回。这样不用停机跑脚本，谁登录谁就被迁移，全部迁完之后明文自然消失（本次实测：5 个账号各登录一次，库里全部变成 `$2a$10$` 开头、长度 60）。`sql/gym_init.sql` 里的初始化数据也已经换成了哈希（明文仍是 123456，因为盐不同所以五条哈希长得完全不一样）。

实测：错误密码 → 「手机号或密码不正确」；正确密码 → 200；改密码（123456→abc123→改回）全流程通；注册新账号、后台开户默认密码 123456 登录成功，查库两条都是 `$2a$10$` 60 字符。

**14. 预约的生命周期（别让"过期课"一直挂着）**

问题：排课的开课时间过了，系统里没有任何地方认这件事，于是同时存在三个坑：

1. 昨天的课还在前台"可约"列表里，点预约还能占名额；
2. 已经上完的预约还能取消，名额和卡次数都退回去（教练那段时间白搭了）；
3. 预约记录永远停在"待上课"，会员端"待上课 N 节"、后台统计全是虚的。

做法分四层，时间和状态各管一段：

| 层 | 处理 |
|---|---|
| 列表 | `/course/schedule/list` 默认只返回 `startTime > now`；后台传 `?all=1` 看全部（含历史） |
| 约课 | 订单服务先校验、给一句人话；课程服务 `book` 的 SQL 再加 `start_time > now()` 兜底——"查完到更新之间刚好开课"这种并发窗口也约不上 |
| 取消 | 开课后会员不能取消（分「已经开始」「已经上完」两种提示）；店长可以，后台需要补偿操作 |
| 收尾 | 定时任务把 `start + duration < now` 且 `status=0` 的预约置为 `1`（已完成），和超时关单挂在同一轮里 |

几个实现细节：

- **缓存里存全量、返回时过滤**：排课列表缓存 60 秒，如果按"未过期"去缓存，缓存期内课开课了列表还会挂着它。所以缓存存全量，两个视图（前台过滤 / 后台不过滤）共用同一个 key，返回时按当前时间算。
- **判定用"结束时间"不是"开始时间"**：课还在上的时候就标"已完成"太早了，学员会觉得记录不对；取消则用"开始时间"——一开始上课就不能退了。
- **批量接口省掉 N 次远程调用**：`booking` 表只有 `schedule_id`，开课时间在课程服务。逐条 `getSchedule` 是多少条预约就多少次 Feign；改成一次拉全量排课做 `Map`，远程调用从 N 次降到 1 次。
- **后台状态列不落库**："已结束/已满"都在前端按当前时间现算，排课表只有一个 `status`（0 未开放 / 1 可预约），省掉一个专门刷状态的定时任务。

实测（示例数据 1~4 号排课是 12-12、12-13 已过，5~8 号是 12-14、12-15 未来）：

```
GET /course/schedule/list            → 只剩 5,6,7,8 四条
GET /course/schedule/list?all=1      → 八条全在（后台用）
预约 id=1（已结束）                  → 「这节已经开始或结束了，约不了」
预约 id=5（未来）                    → 200，名额 0→1、卡次数 -1
把 id=5 改成昨天，会员取消该预约      → 「这节已经上完了，不能取消」
改成 10 分钟前开课，会员取消          → 「课程已经开始了，不能取消」
店长取消同一条                        → 200（补偿操作，名额和次数正常退回）
POST /order/finish-bookings          → 返回 1，该预约 status 变 1（已完成）
后台「标记过期预约」按钮               → 正常弹确认框，没有待处理时提示「没有需要标记的预约」
移动端首页/课程页                     → 只剩 12-14、12-15 的课，日期条「全部 4 节」
```

**15. 退款、开卡、排课编辑、下单数量（业务闭环补全）**

这四项原本都是"主流程旁边缺的那一半"——能买不能退、能约不能改、能开卡不能改次数、能下单不能选数量。

| 功能 | 接口 | 关键规则 |
|---|---|---|
| 订单退款 | `POST /order/{id}/refund`（店长） | 只有 `status=1` 可退；回库存 + 退回**支付时那张卡** + 状态置 3=已退款，三件事跨两个库走全局事务 |
| 后台开卡 | `POST /member/{id}/card`（店长） | 总次数 1~999、余额 ≥ 0、有效期不早于今天；`remainCount` 直接等于总次数，状态默认有效 |
| 排课编辑 | `PUT /course/schedule/{id}`（店长） | 名额不能小于已约人数；已有人约的课不能改到过去；`booked` 不允许被编辑接口修改 |
| 下单数量 | 移动端详情弹层步进器 | 1 ~ 当前库存，按钮实时显示合计；售罄时按钮直接不出现 |

几个设计取舍：

- **退款回钱包，不回卡**：余额挂在会员身上（`member.balance`），支付时记订单上的 `cardId` 只用于展示，退款统一退回会员钱包，并写一条 `wallet_log`。
- **订单状态从 3 个变 4 个**：0 待支付 / 1 已支付 / 2 已取消 / 3 已退款。"取消"和"退款"不能混用一个状态——前者钱没出去，后者钱出去又回来了，报表里要分开算。
- **编辑排课写回原值而不是接收前端全字段**：`booked` 用库里的值写回，即使前端表单里带着 0 也覆盖不掉已约人数。和商品编辑"不收库存"是同一个思路：字段隔离。
- **开卡时 `remainCount` 由服务端定**：前端传什么 rank 都不认，新卡必然"剩余 = 总数"。

实测：

```
李娜下单 2 件（59.80）→ 支付 → 钱包 470.10→410.30、库存 20→18，流水记一条「商城消费 -59.80」
会员自己调退款 → 403（后台退款只有店长能调；移动端走 /refund-self 只退自己的单）
店长退款 → 200，状态 3；钱包回 470.10、库存回 20，流水记一条「商品订单退款 +59.80」
再退一次 → 「只有已支付的订单可以退款」
开卡：总次数 0 → 「总次数必须大于 0」；1000 → 「最多 999 次」
      卡名空白 → 「卡名不能为空」；有效期填昨天 → 「不能早于今天」；会员不存在 → 明确提示
排课编辑：名额 10→12 生效；会员调 → 403；名额 0 → 「名额必须大于 0」
          已有人约后改到过去 → 「这节已经有人约了，开课时间不能改到过去」
          已有人约后名额改小 → 被拦（不能小于已约人数）
移动端：详情页 1→3 件，按钮从 ¥29.90 变 ¥89.70；下单后订单明细 num=3、库存 20→17
```

界面也逐项点过：PC 订单行「已支付」多出"退款"按钮、确认框文案带金额、退完状态变蓝底"已退款"且按钮消失；会员卡弹层多出"给会员开卡"，开完刷新在列表第一行；排课表每行多出"编辑"，弹层预填课程/教练/时间/时长/价格/名额，保存后名额实时更新；移动端商品详情有数量步进器和合计，售罄商品不显示下单按钮。

## 四、数据复位

本地调试前想清空脏数据：

```sql
USE gym;
UPDATE course_schedule SET booked = 0;
UPDATE member_card SET remain_count = total_count;
DELETE FROM booking; DELETE FROM order_item; DELETE FROM orders;
```

如果距上次已经过了几天，前几节排课会变成"已结束"、前台看不到，一键把它们挪到未来：

```sql
-- 把已经开过课的排课整体往后挪 30 天，名额清零
UPDATE course_schedule SET start_time = DATE_ADD(start_time, INTERVAL 30 DAY), booked = 0 WHERE start_time < NOW();
```

## 五、踩坑记录

1. Spring Boot 4.2.0 配不上 Spring Cloud 2023 / SCA 2023，必须降到 3.2.12。
2. MyBatis-Plus 3.5.9 把 jsqlparser 拆出去了，分页插件要额外引 `mybatis-plus-jsqlparser`。
3. 网关不能引 `spring-boot-starter-web`，否则 WebFlux 和 Servlet 两个容器打架。
4. `StripPrefix` 的数字要按路径段数算：`/api/shop/product/list` 转发到 `/product/list` 得剥 2 段。
5. Seata 客户端连不上 TC，多半是 TC 在 Nacos 里注册的 IP 和本机当前 IP 不一致（换 WiFi 就会变），重启 TC 即可。
6. JDK17 + 中文 Windows 编译带中文字面量的 Java 源文件会按 GBK 编码，入库乱码；建库脚本一律走 UTF-8 的 .sql 文件。
7. `booking` 表有 `(member_id, schedule_id)` 唯一键，取消后重新约同一节课不能 insert，要把原记录改回待上课。
8. 前端一开始用 Vue3 + Element Plus 的 CDN 全局包，表格列渲染错乱，最后改成零依赖原生实现，离线也能跑。
9. 取消类接口最容易漏归属校验：最早的 `POST /order/booking/{id}/cancel` 只认 id，任何登录用户猜个 id 就能把别人的课退掉（名额和次数都会退）。补的时候把 uid/role 从网关头一路传到 Service，先校验 `booking.memberId == uid`，再动数据。
10. 原生 `confirm()` 会阻塞页面 JS，在浏览器自动化里直接卡死（evaluate 超时）。PC 和移动端都换成了页面内弹层（`confirmBox` / `confirmSheet`），顺手 UI 也统一了。
11. 下单扣了库存但用户不付款，库存就永远被占着——必须靠超时关单补回来。定时任务里要逐单提交，而且 Seata 的 `@GlobalTransactional` 在同一个类里自调用不生效（绕过了 Spring 代理），得抽成独立的 bean。
12. 给网关加 Redis 配置时把 `data:` 段插进了 `spring.cloud` 中间，后面的 `sentinel`、`gateway` 跟着错缩进挂到了 `data` 下面：服务能正常启动、端口也在听，但**一条路由都没加载**，所有接口返回 404。YAML 缩进事故不会报错，验证时要看日志里 `RouteDefinitionRouteLocator` 是否真的加载了路由，或者直接压一个接口看返回。

## 六、RocketMQ：待支付订单超时自动关闭

### 6.1 为什么这里值得上 MQ

原来的做法是 `OrderTimeoutTask` 每分钟扫一次 `orders` 表，捞 `status=0 且创建时间超过 15 分钟` 的单批量关。问题不在能不能用，在于：

- **订单量一大就是全表扫**，扫得越久、间隔越长，关单越不及时；
- 每张单都被反复检查几十次（15 分钟 / 1 分钟 = 15 轮），绝大多数是白跑；
- 想给不同商品设不同付款时限（生鲜 10 分钟、普通 30 分钟），定时任务改起来很别扭。

改成延迟消息后，逻辑变成「下单时给这单预约一个闹钟，到点只叫醒这一单」：

```
下单成功 ──发延迟消息──> Broker 存着，到点才投回真实 Topic
                              │
                              ▼ 到点
                    消费者收到 → 查库 → 没付款就关单回库存
```

代价是多了一个中间件依赖，所以定时任务**没有删**，留下来当兜底：MQ 挂掉、消息丢失，那张单还能被扫到。两条路径并存，靠关单方法里的状态二次确认保证不会重复回库存。

### 6.2 改了哪些文件

| 文件 | 作用 |
|---|---|
| 父 `pom.xml` | 锁 `rocketmq-client` 版本 4.9.7 |
| `gym-order/pom.xml` | 引 `rocketmq-client` |
| `order/mq/MqConstants.java` | Topic / Tag / Group 常量，外加 4.x 的 18 个延迟档位表 |
| `order/mq/RocketMQProducerConfig.java` | `DefaultMQProducer` 交给 Spring 管，启动失败只打日志不影响服务 |
| `order/mq/OrderTimeoutProducer.java` | 发「到点检查」消息；按剩余时间挑档位补发 |
| `order/mq/OrderTimeoutConsumer.java` | 消费：查库 → 判断 → 关单或补发 |
| `order/service/impl/OrderServiceImpl.java` | 下单成功后在 `afterCommit` 里发消息 |
| `order/service/impl/OrderCloser.java` | `closeOne` 开头加状态二次确认（幂等） |
| `application.yml` | `rocketmq.name-server`、`gym.order.mq-delay-level` |
| `rocketmq/broker.conf` | 本地开发 Broker 配置（`127.0.0.1:10911`、自动建 Topic/消费组） |
| `启动健身房.ps1` | 一键启动 NameServer(9876) + Broker(10911)，低内存参数，体检新增两项端口 |

### 6.3 四个必须注意的地方

**① 消息一定要在事务提交后发。**
`createOrder` 带 `@GlobalTransactional` + `@Transactional`，在方法体里直接发，万一下面抛异常回滚了，消息已经出门，消费者跑去库里查不到这单。用 `TransactionSynchronizationManager.registerSynchronization(afterCommit)` 包一层，只有真落库了才发。副作用也正好：`fail=true` 模拟异常时事务回滚，`afterCommit` 根本不触发，天然不会发消息。

**② 消费端不能盲信消息。**
消息只说「订单 27 该检查了」，不代表 27 现在还没付。用户可能第 14 分 59 秒付了款，消息 15 分整才到。所以消费第一步永远是 `selectById` 现查状态，`status != 0` 直接跳过。

**③ 关单必须幂等。**
RocketMQ 只保证 at-least-once，同一条消息可能来两遍；再加上定时任务也在兜底，两条路径可能同时盯上同一单。`OrderCloser.closeOne` 开头加了状态二次确认，不是待支付就直接 return——否则会出现「库存回两次、越退越多」。

**④ 4.x 没有 15 分钟这个档位。**
18 个档位是 `1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h`，付款时限要 15 分钟，只能选 10m 或 20m。这里的解法是**两段接力**：下单发 10 分钟档，到点发现还没超时就按剩余时间补发一条 5 分钟的，凑够 15 分钟。既避开档位限制，也不会把「第 12 分钟才付款」的用户误伤。

### 6.4 实测记录（2026-12-15）

为了看效果，启动时把时限临时改成 1 分钟（`--gym.order.pay-timeout-minutes=1 --gym.order.mq-delay-level=5`），并把定时任务间隔拉到 1 小时排除兜底干扰。

**场景一：下单不付款 → 自动关单**

| 时刻 | 事件 |
|---|---|
| 14:42:26 | `POST /api/order/submit?productId=1&num=1&memberId=2` → 订单 27，状态 0，库存 19→18 |
| 14:42:28 | 日志：`[MQ] 首段超时检查消息已投递 orderId=27 level=5(60s) status=SEND_OK` |
| 14:43:28 | 消费者收到：`[MQ] 订单 27 超时未支付，已自动关闭（等待 60 秒）` |
| 14:43:46 | 查库：订单 27 状态 = 2（已取消），商品 1 库存 18 → **19** |

从投递到消费正好 60 秒，库存一分不差地回来了。

**场景二：下单后立刻付款 → 不能被误关**

| 时刻 | 事件 |
|---|---|
| 14:44:12 | 下单 28，随即 `POST /api/order/28/pay` → 状态 1 |
| 14:45:12 | 延迟消息到达，消费者：`[MQ] 订单 28 当前状态=1，不需要关单` |
| 之后 | 订单 28 状态恒为 1 |

这条最能说明「为什么消费端必须查库」——要是收到消息就关，用户的钱就白付了。

### 6.5 本地验证超时关单

正式配置是 15 分钟，本地验证等不起，可用参数覆盖为 1 分钟：

```powershell
java -jar gym-order-1.0-SNAPSHOT.jar `
  --gym.order.pay-timeout-minutes=1 `
  --gym.order.mq-delay-level=5 `
  --gym.order.sweep-interval-ms=3600000
```

- `pay-timeout-minutes=1`：1 分钟不付就关
- `mq-delay-level=5`：延迟档位 5 对应 60 秒（档位是 4.x 的固定 18 档，不是随便填秒数）
- `sweep-interval-ms=3600000`：把定时任务拉到 1 小时，证明关单确实是 MQ 干的，不是定时任务顺手关的

不覆盖任何参数、直接 `java -jar` 就是正式的 15 分钟配置。

跑之前确认 NameServer（9876）和 Broker（10911）都起着——一键启动脚本已经会自动拉起这两项并体检端口；如果本机内存紧张，脚本用的是 128MB / 256MB 的低堆参数。MQ 没起时下单日志会打「消息发送失败，将由定时任务兜底」，单照下、功能不挂——这就是降级设计的意义。

## 七、智能助手（Function Calling）

新增独立模块 `gym-ai`（端口 8084，Spring Boot 3.4.3 + Spring AI 1.0.0-M6 + DeepSeek），通过网关统一入口 `POST /api/ai/chat` 访问，移动端右下角「问问小炼」进入聊天面板。

**链路**：移动端 → 网关（JWT 鉴权 / 角色隔离 / 限流，注入 X-User-Id、X-User-Role）→ gym-ai（Spring AI ChatClient + 会话记忆）→ 模型决定调用 @Tool → 工具携带原始 token 调网关 → 各业务微服务。

**已接入的只读工具（GymTools）**：

| 工具 | 作用 | 复用的接口 |
|---|---|---|
| getMyMembership | 昵称、钱包余额、会员卡剩余次数/到期日 | /api/member/{uid}、/wallet、/cards |
| listCourses / listCoaches | 课程与教练查询、按难度/价格/专长筛选 | /api/course/list、/coach/list |
| listSchedules | 可预约排课（课程、教练、时间、剩余名额） | /api/course/schedule/list |
| listProducts | 在售商品、价格、库存 | /api/shop/product/list |
| getMyOrders / getOrderItems | 我的订单与订单明细 | /api/order/list、/{id}/items |
| getMyBookings | 我的预约（补齐课程名、教练、时间） | /api/order/booking/list、/api/course/schedule/list |
| listTrainingPlans / getMyTrainingPlan | 训练计划列表与我的当前计划 | /api/training/plan/list、/my-plan |
| getActionGuide | 动作库与动作要点 | /api/training/action/list |
| getTrainingStats / listTrainingRecords | 训练复盘统计与最近训练记录 | /api/training/stats、/record/list |

**设计要点**：

1. 只读工具自动调用；约课、下单、支付、退款等写操作不交给模型执行，回答中引导用户去对应页面操作。
2. 工具不直接查库，也不信任模型传入的 memberId：身份只取网关验签后注入的 X-User-Id，工具调用再到网关走一遍鉴权与归属校验。
3. 为什么选 Function Calling 而不是 RAG：排课名额、余额、库存、订单状态都是实时结构化数据，必须查接口；RAG 适合静态知识，后续可作为动作/训练知识库补充。
4. 会话记忆按 chatId 存在内存中；退出登录或点击「新对话」会重置会话。

**启动**：`启动健身房.ps1` / `start-all.ps1` 已包含 `gym-ai`（8084），网关路由已加 `/api/ai/**`。模型密钥可用环境变量 `DEEPSEEK_API_KEY` 覆盖。

## 八、体验完善（v11）

1. **示例数据保鲜**：`sql/upgrade_v11_demo_refresh.sql` 按执行当天 `CURDATE()` 重新对齐排课、预约、订单、钱包流水和训练记录，排课覆盖今天起 7 天（每天 2 节），会员李娜保留 1 条「待上课」预约。调试前或换日期后执行一次即可；执行后删除 Redis key `gym:course:schedules`。训练计划名称也同步改为产品化名称（三分化增肌 · 基础期等）。
2. **订单页**：增加「全部 / 待支付 / 已支付 / 已取消 / 已退款」筛选；订单列表直接展示商品摘要（如 `鸡胸肉沙拉 × 3`）；`OrderServiceImpl.listOrders` 一次批量查出订单明细挂到 `Orders.items`，不再每单请求一次；「申请退款」收进订单详情弹层，避免列表误点。
3. **我的会员卡**：分「当前可用」与「历史卡 · 已用完 / 已失效」两组展示，历史卡标注卡号；小炼 `getMyMembership` 同步改为返回 `cards`（可用卡）+ `inactiveCards`（历史卡），回答口径与页面一致。
4. **小炼快捷动作**：回答下方按内容生成跳转按钮（查看余额与会员卡 / 去课程页约课 / 查看训练计划 / 去商城看看 / 查看订单）；有聊天记录时「新对话」需二次点击确认。
5. **训练页**：次要按钮「查看整套计划 / 更换计划」并排展示减少首屏高度；训练页右下角悬浮按钮收成圆形图标，避免遮挡「复盘」Tab。
6. **首屏限流优化**：移动端对会员卡、预约列表、排课列表增加 4 秒请求合并缓存，约课/取消/买卡后主动失效，解决首屏并发重复请求触发的网关 429。
## 九、小炼 RAG（训练与营养科普知识库）

小炼现在是 **Function Calling + RAG 混合模式**：

- **Function Calling** 负责实时业务数据：余额、会员卡、排课、订单、预约、训练计划/记录等，全部走网关复用鉴权。
- **RAG** 负责相对稳定的训练与营养科普：蛋白质摄入、训练频率、新手计划、热身拉伸、肩颈放松、增肌减脂、恢复睡眠、训练前后饮食与补剂、团课搭配，共 9 篇 Markdown、35 个知识片段，放在 `gym-ai/src/main/resources/knowledge/`。

**本地向量化，不依赖额外 API Key**：

- 模型：`BAAI/bge-small-zh-v1.5` int8 ONNX（约 24MB）+ `tokenizer.json`，放在 `gym-ai/src/main/resources/onnx/`，随 jar 打包，首次启动不需要联网（仓库未提交 `model.onnx`，克隆后需将该文件放入此目录）。
- 实现：`OnnxBgeEmbeddingModel` 用 ONNX Runtime 推理，attention mask 均值池化 + L2 归一化，输出 512 维向量；没有使用 Spring AI 的 `TransformersEmbeddingModel`，避免 DJL 拉取 PyTorch 本地库和 OrtEnvironment 冲突。
- 检索：启动时按 Markdown 二级标题切分并写入 `SimpleVectorStore`（内存）；提问时余弦相似度召回 Top4，相似度阈值默认 `0.52`，低于阈值不注入 Prompt。业务查询（余额、订单、商城价格、排课名额等）会先被业务意图守卫拦截，不进入 RAG，避免误注入科普资料。
- 多轮追问：`AiController` 从 `ChatMemory` 读取同一 `chatId` 的上一轮用户问题；当前句是短问句或带“那/这个/多久/几次/呢”等承接词时，用“上一轮问题 + 当前问题”做上下文检索，并与当前句检索结果去重合并，解决“那一周练几次？”省略主语导致检索跑偏。
- 汇总：`KnowledgeBaseService.buildContext` 把命中的片段拼成【知识库参考资料】注入系统提示词，模型回答末尾标注“参考知识库：文章标题”。

**调试与评测接口**（经网关需登录 token）：

- `GET /api/ai/knowledge/status`：知识库是否就绪、文档数、片段数、默认阈值、评测样例数。
- `GET /api/ai/knowledge/search?q=增肌吃多少蛋白&topK=4&threshold=0.3`：查看召回片段及相似度；可选 `context=上一轮问题` 传入上文做多轮检索。
- `GET /api/ai/knowledge/evaluate?threshold=0.52&compare=true`：运行 RAG 评测集，返回 Hit@1、Hit@4、MRR、小节命中率、业务问题误注入率及多阈值对比（不调用 DeepSeek）。
- 评测集与报告：`gym-ai/src/main/resources/knowledge/eval/questions.json`（37 条科普正样本 + 8 条业务负样本）、`gym-ai/RAG_EVALUATION.md`。

**实测**：启动约 4 秒（知识库向量化约 0.5 秒）；“增肌吃多少蛋白”“新手一周练几次”“肩颈不舒服怎么练”能命中并引用知识库；`0.52` 阈值下正样本 Hit@1 / Hit@4 / MRR 均为 100%，业务负样本误注入率 0%。