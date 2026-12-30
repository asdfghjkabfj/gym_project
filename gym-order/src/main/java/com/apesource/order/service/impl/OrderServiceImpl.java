package com.apesource.order.service.impl;

import com.apesource.common.BizException;
import com.apesource.common.PageResult;
import com.apesource.common.Result;
import com.apesource.common.dto.CourseScheduleDTO;
import com.apesource.common.dto.MemberCardDTO;
import com.apesource.common.dto.MemberDTO;
import com.apesource.common.dto.ProductDTO;
import com.apesource.order.domain.Booking;
import com.apesource.order.domain.OrderItem;
import com.apesource.order.domain.Orders;
import com.apesource.order.feign.CourseClient;
import com.apesource.order.feign.MemberClient;
import com.apesource.order.feign.ShopClient;
import com.apesource.order.mapper.BookingMapper;
import com.apesource.order.mapper.OrderItemMapper;
import com.apesource.order.mapper.OrdersMapper;
import com.apesource.order.service.IOrderService;
import com.apesource.order.vo.BookingVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class OrderServiceImpl implements IOrderService {

    /** 下单防重锁：同一个会员 + 同一个商品，3 秒内只放一个请求进来 */
    private static final String SUBMIT_LOCK = "gym:order:submit:";

    private final CourseClient courseClient;
    private final MemberClient memberClient;
    private final ShopClient shopClient;
    private final BookingMapper bookingMapper;
    private final OrdersMapper ordersMapper;
    private final OrderItemMapper orderItemMapper;
    private final StringRedisTemplate redis;
    private final OrderCloser orderCloser;
    private final com.apesource.order.mq.OrderTimeoutProducer timeoutProducer;

    @org.springframework.beans.factory.annotation.Value("${gym.order.pay-timeout-minutes:15}")
    private long payTimeoutMinutes;

    @org.springframework.beans.factory.annotation.Value("${gym.order.sweep-batch:50}")
    private int sweepBatch;

    public OrderServiceImpl(CourseClient courseClient, MemberClient memberClient, ShopClient shopClient,
                            BookingMapper bookingMapper, OrdersMapper ordersMapper, OrderItemMapper orderItemMapper,
                            StringRedisTemplate redis, OrderCloser orderCloser,
                            com.apesource.order.mq.OrderTimeoutProducer timeoutProducer) {
        this.courseClient = courseClient;
        this.memberClient = memberClient;
        this.shopClient = shopClient;
        this.bookingMapper = bookingMapper;
        this.ordersMapper = ordersMapper;
        this.orderItemMapper = orderItemMapper;
        this.redis = redis;
        this.orderCloser = orderCloser;
        this.timeoutProducer = timeoutProducer;
    }

    /**
     * 约课：改名额（课程服务）→ 扣次数（会员服务）→ 写预约（订单服务）三步，
     * 跨了三个库，靠 @GlobalTransactional 把它们绑成一个整体：任何一步抛异常，
     * 前面已经提交的扣减由 TC 挨个回滚，不会出现"名额扣了、次数扣了、预约没记录"。
     *
     * 卡的处理是这次补的：先挑一张"有效 + 有次数 + 没过期"的卡，把 cardId 记进预约记录，
     * 扣也扣这张卡。这样会员有多张卡时，退课才能退回原来那张，不会扣这张退那张。
     */
    @Override
    @GlobalTransactional(name = "gym-create-booking", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public Booking createBooking(Long memberId, Long scheduleId, boolean fail) {
        // ① 查排课
        CourseScheduleDTO schedule = unwrap(courseClient.getSchedule(scheduleId), "查询排课失败");
        // 已经开课的排课不能再约：课程服务里 book 的 SQL 也带了 start_time > now() 兜底，
        // 这里提前拦一次，是为了给前端一句人话，也省掉后面几次远程调用
        if (schedule.getStartTime() != null && !schedule.getStartTime().isAfter(LocalDateTime.now())) {
            throw new BizException("这节已经开始或结束了，约不了");
        }
        if (schedule.getCapacity() == null || schedule.getBooked() >= schedule.getCapacity()) {
            throw new BizException("该课程名额已满");
        }

        // ② 有可用次卡就扣次；没有就按这节的单节价从钱包扣（散客价，答不上"没卡怎么约课"）
        MemberCardDTO card = null;
        try {
            card = pickCard(memberId);
        } catch (BizException e) {
            card = null;   // 没卡不是错误，下面走钱包支付
        }
        BigDecimal payAmount = BigDecimal.ZERO;
        if (card != null) {
            System.out.println(">>> [订单] 会员 " + memberId + " 使用卡 " + card.getId()
                    + "（" + card.getCardName() + "，剩余 "
                    + (card.getRemainCount() != null && card.getRemainCount() < 0 ? "不限次" : card.getRemainCount() + " 次") + "）");
        } else {
            double p = schedule.getPrice() == null ? 0D : schedule.getPrice();
            if (p <= 0) {
                throw new BizException("该会员没有可用的会员卡，这节课也没设单节价，约不了");
            }
            payAmount = BigDecimal.valueOf(p);
            System.out.println(">>> [订单] 会员 " + memberId + " 没有可用次卡，改从钱包付单节价 " + payAmount);
        }

        // ③ 占名额（课程服务）
        unwrap(courseClient.book(scheduleId, 1), "占名额失败");
        System.out.println(">>> [订单] 排课 " + scheduleId + " 名额已占，剩余 "
                + (schedule.getCapacity() - schedule.getBooked() - 1));

        // ④ 扣次卡 或 扣钱包
        if (card != null) {
            unwrap(memberClient.deductByCard(card.getId()), "扣课失败");
            System.out.println(">>> [订单] 卡 " + card.getId() + " 次数已扣");
        } else {
            unwrap(memberClient.payByWallet(memberId, payAmount, 4, scheduleId, null), "余额支付失败");
            System.out.println(">>> [订单] 会员 " + memberId + " 钱包扣 " + payAmount + " 成功");
        }

        // ⑤ 写预约记录（订单服务自己的库），把用的是哪张卡记下来
        // booking 表有唯一键 (member_id, schedule_id)，取消过的记录还留在表里，
        // 所以"取消后再约同一节课"不能 insert，要把那条记录改回待上课。
        Booking booking = bookingMapper.selectOne(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getMemberId, memberId)
                .eq(Booking::getScheduleId, scheduleId));
        if (booking == null) {
            booking = new Booking();
            booking.setMemberId(memberId);
            booking.setScheduleId(scheduleId);
            booking.setCardId(card == null ? null : card.getId());
            booking.setPayAmount(payAmount);
            booking.setStatus(0);
            booking.setCreateTime(LocalDateTime.now());
            bookingMapper.insert(booking);
        } else if (booking.getStatus() != null && booking.getStatus() == 2) {
            booking.setCardId(card == null ? null : card.getId());
            booking.setPayAmount(payAmount);
            booking.setStatus(0);
            booking.setCreateTime(LocalDateTime.now());
            bookingMapper.updateById(booking);
        } else {
            throw new BizException("这节课你已经约过了");
        }
        System.out.println(">>> [订单] 预约记录已插入 id=" + booking.getId()
                + "，cardId=" + booking.getCardId());

        if (fail) {
            // 故意制造异常：模拟"最后一个环节出错"
            throw new BizException("模拟异常：预约最后一步失败（fail=true 触发）");
        }
        return booking;
    }

    @Override
    @GlobalTransactional(name = "gym-cancel-booking", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public void cancelBooking(Long bookingId, Long viewerId, boolean admin) {
        Booking booking = bookingMapper.selectById(bookingId);
        if (booking == null || booking.getStatus() == 2) {
            throw new BizException("预约不存在或已取消");
        }
        // 归属校验：不然任何人拿个 id 就能把别人的课退掉（名额和次数都会退，等于替别人操作）
        if (!admin && !booking.getMemberId().equals(viewerId)) {
            throw new BizException(403, "无权取消他人的预约");
        }
        // 时间校验：已经开课/上完的课不能退——名额退了、次数退了，教练这段时间也回不来。
        // 店长例外：后台需要能做补偿操作（比如学员临时请假、系统对账），所以只拦普通会员。
        if (!admin) {
            CourseScheduleDTO schedule = unwrap(courseClient.getSchedule(booking.getScheduleId()), "查询排课失败");
            LocalDateTime start = schedule.getStartTime();
            int duration = schedule.getDuration() == null ? 45 : schedule.getDuration();
            if (start != null && !start.isAfter(LocalDateTime.now())) {
                throw new BizException(start.plusMinutes(duration).isBefore(LocalDateTime.now())
                        ? "这节已经上完了，不能取消"
                        : "课程已经开始了，不能取消");
            }
        }
        unwrap(courseClient.refund(booking.getScheduleId(), 1), "退名额失败");
        // 退钱还是退次数，看当初是怎么付的：
        // payAmount > 0 = 钱包付的散客价，原路退回钱包；否则退回当初扣的那张卡
        if (booking.getPayAmount() != null && booking.getPayAmount().compareTo(BigDecimal.ZERO) > 0) {
            unwrap(memberClient.refundToWallet(booking.getMemberId(), booking.getPayAmount(), 6, bookingId, null), "退款失败");
            System.out.println(">>> [订单] 预约 " + bookingId + " 是钱包支付的，退回 " + booking.getPayAmount());
        } else if (booking.getCardId() != null) {
            unwrap(memberClient.refundByCard(booking.getCardId()), "退次数失败");
        } else {
            unwrap(memberClient.refund(booking.getMemberId()), "退次数失败");
        }
        booking.setStatus(2);
        bookingMapper.updateById(booking);
    }

    /**
     * 取消订单：只允许撤"待支付"的单。
     * 库存是下单时扣掉的，撤单要把件数还回商品服务，所以这里也是跨库操作，走全局事务：
     * 回库存成功但改状态失败（或者反过来）都会一起回滚，不会出现"库存回来了、订单还挂着待支付"。
     * 已支付（status=1）不允许在这里取消——钱已经从会员卡扣走，得走退款，这版没做。
     */
    @Override
    @GlobalTransactional(name = "gym-cancel-order", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public Orders cancelOrder(Long orderId, Long viewerId, boolean admin) {
        Orders order = ordersMapper.selectById(orderId);
        if (order == null) {
            throw new BizException("订单不存在，id=" + orderId);
        }
        if (!admin && !order.getMemberId().equals(viewerId)) {
            throw new BizException(403, "无权取消他人的订单");
        }
        if (order.getStatus() == null || order.getStatus() != 0) {
            throw new BizException("只有待支付的订单可以取消");
        }

        // ① 把明细里的件数还回库存（商品服务）
        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, orderId));
        for (OrderItem item : items) {
            unwrap(shopClient.refund(item.getProductId(), item.getNum()), "回库存失败");
        }
        System.out.println(">>> [订单] 订单 " + order.getOrderNo() + " 已回库存 " + items.size() + " 项");

        // ② 改状态为已取消（订单服务自己的库）
        order.setStatus(2);
        ordersMapper.updateById(order);
        System.out.println(">>> [订单] 订单 " + order.getOrderNo() + " 已取消");
        return order;
    }

    @Override
    @GlobalTransactional(name = "gym-create-order", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public Orders createOrder(Long memberId, Long productId, int num, boolean fail) {
        // ⓪ 防重复提交：SETNX，只有第一次能设置成功
        //    为什么放在这里而不是前端禁按钮：用户双击、网络重试、脚本刷接口都能绕过前端。
        //    为什么是 3 秒：够挡住手抖连点，又不会影响正常的"再买一单"。
        String lockKey = SUBMIT_LOCK + memberId + ":" + productId;
        Boolean locked = redis.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(3));
        if (!Boolean.TRUE.equals(locked)) {
            throw new BizException("请勿重复提交，稍后再试");
        }

        // ① 查商品
        ProductDTO product = unwrap(shopClient.getProduct(productId), "查询商品失败");
        if (product == null) {
            throw new BizException("商品不存在");
        }
        if (product.getStock() == null || product.getStock() < num) {
            throw new BizException("库存不足，当前仅剩 " + product.getStock() + " 件");
        }

        // ② 扣库存（商品服务）
        unwrap(shopClient.deduct(productId, num), "扣库存失败");

        // ③ 写订单 + 明细（订单服务自己的库）
        Orders order = new Orders();
        order.setOrderNo(genOrderNo());
        order.setMemberId(memberId);
        order.setTotalAmount(BigDecimal.valueOf(product.getPrice()).multiply(BigDecimal.valueOf(num)));
        order.setStatus(0);
        order.setCreateTime(LocalDateTime.now());
        ordersMapper.insert(order);

        OrderItem item = new OrderItem();
        item.setOrderId(order.getId());
        item.setProductId(productId);
        item.setProductName(product.getName());
        item.setPrice(BigDecimal.valueOf(product.getPrice()));
        item.setNum(num);
        item.setAmount(order.getTotalAmount());
        orderItemMapper.insert(item);
        System.out.println(">>> [订单] 订单已创建 " + order.getOrderNo() + "，金额 " + order.getTotalAmount());

        if (fail) {
            throw new BizException("模拟异常：下单最后一步失败（fail=true 触发）");
        }

        /*
         * ④ 给这单预约一个「到点检查」的闹钟（RocketMQ 延迟消息）。
         *
         * 为什么不在上面随便找个地方直接发：
         *   这个方法是 @GlobalTransactional + @Transactional，方法体执行完事务才提交。
         *   在方法里直接发，万一后面抛异常回滚了，消息已经出门 -> 消费者去库里查不到这单，白跑一趟。
         *   用 afterCommit 注册，保证「真的落库了才发」。
         *
         * 为什么 fail=true 时不会发：
         *   上面先抛异常，事务回滚，afterCommit 根本不会被触发，天然就对了。
         */
        final Long newOrderId = order.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    timeoutProducer.sendTimeoutCheck(newOrderId);
                }
            });
        } else {
            // 理论上走不到（方法自带事务），留着防身
            timeoutProducer.sendTimeoutCheck(newOrderId);
        }
        return order;
    }

    /**
     * 把已经上完的预约标成"已完成"。
     *
     * 关键点：booking 表里只有 schedule_id，开课时间在课程服务。
     * 如果逐条 getSchedule，一节一节课就是一次远程调用；这里改成"一次拉全量排课做 Map"，
     * 之后在内存里对照时间——同样的结果，远程调用从 N 次降到 1 次。
     *
     * 只改订单服务自己的表，不跨库，所以不需要 @GlobalTransactional。
     */
    @Override
    public int finishExpiredBookings(Integer batch) {
        int limit = (batch == null || batch <= 0) ? sweepBatch : batch;

        // 只看"待上课"的（status=0）：已取消、已完成的都不用管
        List<Booking> list = bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getStatus, 0)
                .orderByAsc(Booking::getId)
                .last("limit " + limit));
        if (list.isEmpty()) {
            return 0;
        }

        // 一次拿全量排课（all=true），做成 id -> 排课 的 Map
        List<CourseScheduleDTO> schedules = unwrap(courseClient.schedules(true), "查询排课列表失败");
        java.util.Map<Long, CourseScheduleDTO> scheduleMap = new java.util.HashMap<>();
        if (schedules != null) {
            for (CourseScheduleDTO s : schedules) {
                scheduleMap.put(s.getId(), s);
            }
        }

        LocalDateTime now = LocalDateTime.now();
        int done = 0;
        for (Booking b : list) {
            try {
                CourseScheduleDTO s = scheduleMap.get(b.getScheduleId());
                if (s == null || s.getStartTime() == null) {
                    continue;   // 排课被删了，保持原状，人工处理
                }
                int duration = s.getDuration() == null ? 45 : s.getDuration();
                // 用"开课时间 + 时长 < 现在"判断，而不是"已开课"——
                // 课还在上的时候就标已完成太早了，学员会觉得记录不对
                if (!s.getStartTime().plusMinutes(duration).isBefore(now)) {
                    continue;
                }
                b.setStatus(1);
                bookingMapper.updateById(b);
                done++;
            } catch (Exception e) {
                // 单条失败不影响其它记录
                System.out.println(">>> [订单] 标记预约完成失败 id=" + b.getId() + "：" + e.getMessage());
            }
        }
        if (done > 0) {
            System.out.println(">>> [订单] 已把 " + done + " 条过期预约标记为已完成");
        }
        return done;
    }

    @Override
    public List<Booking> listBookings(Long memberId) {
        return bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getMemberId, memberId)
                .orderByDesc(Booking::getId));
    }

    @Override
    public List<Orders> listOrders(Long memberId) {
        List<Orders> list = ordersMapper.selectList(new LambdaQueryWrapper<Orders>()
                .eq(Orders::getMemberId, memberId)
                .orderByDesc(Orders::getId));
        if (list.isEmpty()) {
            return list;
        }
        // 一次把所有订单的明细查出来，按 orderId 分组挂回订单，避免前端每单再发一次请求
        List<Long> orderIds = list.stream().map(Orders::getId).toList();
        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .in(OrderItem::getOrderId, orderIds)
                .orderByAsc(OrderItem::getId));
        java.util.Map<Long, List<OrderItem>> grouped = new java.util.HashMap<>();
        for (OrderItem item : items) {
            grouped.computeIfAbsent(item.getOrderId(), k -> new java.util.ArrayList<>()).add(item);
        }
        for (Orders o : list) {
            o.setItems(grouped.getOrDefault(o.getId(), new java.util.ArrayList<>()));
        }
        return list;
    }

    /**
     * 挑一张能扣的卡：状态有效、次数够、没过期。
     * <b>次数卡优先</b>：次卡是有次数上限、会过期的，先扣它才不会浪费；
     * 时长卡（月/季/年，remainCount &lt; 0 表示不限次）放最后兜底。
     * 同为次数卡时扣剩余最少的（快用完的先用），对会员最划算。
     */
    private MemberCardDTO pickCard(Long memberId) {
        List<MemberCardDTO> cards = unwrap(memberClient.cards(memberId), "查询会员卡失败");
        if (cards == null || cards.isEmpty()) {
            throw new BizException("该会员没有会员卡");
        }
        LocalDate today = LocalDate.now();
        return cards.stream()
                .filter(c -> c.getStatus() != null && c.getStatus() == 1)
                .filter(c -> c.getRemainCount() != null && (c.getRemainCount() < 0 || c.getRemainCount() > 0))
                .filter(c -> c.getExpireDate() == null || !c.getExpireDate().isBefore(today))
                .max(Comparator
                        .comparingInt((MemberCardDTO c) -> c.getRemainCount() < 0 ? 0 : 1)
                        .thenComparingInt(c -> c.getRemainCount() < 0 ? 0 : -c.getRemainCount()))
                .orElseThrow(() -> new BizException("该会员没有可用的会员卡（次数不足或已过期）"));
    }

    @Override
    public PageResult<Orders> pageOrders(long page, long size, Integer status) {
        LambdaQueryWrapper<Orders> qw = new LambdaQueryWrapper<>();
        if (status != null) {
            qw.eq(Orders::getStatus, status);
        }
        qw.orderByDesc(Orders::getId);
        Page<Orders> p = ordersMapper.selectPage(new Page<>(page, size), qw);
        // 一页里会员往往重复，同一个 memberId 只查一次昵称
        java.util.Map<Long, String> nameCache = new java.util.HashMap<>();
        for (Orders o : p.getRecords()) {
            String name = nameCache.get(o.getMemberId());
            if (name == null) {
                try {
                    MemberDTO d = unwrap(memberClient.detail(o.getMemberId()), "查会员昵称");
                    name = d == null ? null : d.getNickname();
                } catch (Exception ignore) {
                    // 会员查不到不影响订单列表，退回显示"会员#id"
                }
                if (name != null) {
                    nameCache.put(o.getMemberId(), name);
                }
            }
            o.setMemberName(name);
        }
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    @Override
    public List<OrderItem> itemsOf(Long orderId, Long viewerId, boolean admin) {
        // 订单明细也是隐私：会员只能看自己的单，店长随便看
        Orders order = ordersMapper.selectById(orderId);
        if (order == null) {
            throw new BizException("订单不存在，id=" + orderId);
        }
        if (!admin && !order.getMemberId().equals(viewerId)) {
            throw new BizException(403, "无权查看他人的订单");
        }
        return orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, orderId));
    }

    /**
     * 后台预约分页：booking 表里只有 id，得把"谁、哪节课、哪个教练"补上才看得懂。
     * 这些名字在别的服务里，所以这里逐行调 Feign 补名称。
     * 单行补名字失败（比如课程被删了）只留空，不能让整个列表报错。
     */
    @Override
    public PageResult<BookingVO> pageBookings(long page, long size, Long memberId) {
        LambdaQueryWrapper<Booking> qw = new LambdaQueryWrapper<>();
        if (memberId != null) {
            qw.eq(Booking::getMemberId, memberId);
        }
        qw.orderByDesc(Booking::getId);
        Page<Booking> p = bookingMapper.selectPage(new Page<>(page, size), qw);
        // 一页里同一个会员可能约了好几节，卡列表只查一次，别每条都调 Feign
        java.util.Map<Long, java.util.Map<Long, String>> cardNameCache = new java.util.HashMap<>();
        List<BookingVO> list = p.getRecords().stream().map(b -> {
            BookingVO vo = new BookingVO();
            vo.setId(b.getId());
            vo.setMemberId(b.getMemberId());
            vo.setScheduleId(b.getScheduleId());
            vo.setCardId(b.getCardId());
            vo.setPayAmount(b.getPayAmount());
            vo.setStatus(b.getStatus());
            vo.setCreateTime(b.getCreateTime());
            // 卡号对店长没意义，换成卡名（次卡/月卡/20次私教卡）
            if (b.getCardId() != null) {
                java.util.Map<Long, String> byId = cardNameCache.get(b.getMemberId());
                if (byId == null) {
                    byId = new java.util.HashMap<>();
                    try {
                        List<MemberCardDTO> cards = unwrap(memberClient.cards(b.getMemberId()), "查会员卡");
                        for (MemberCardDTO c : cards) {
                            byId.put(c.getId(), c.getCardName());
                        }
                    } catch (Exception ignore) {
                        // 卡查不到就不显示卡名，列表照常返回
                    }
                    cardNameCache.put(b.getMemberId(), byId);
                }
                vo.setCardName(byId.get(b.getCardId()));
            }
            try {
                CourseScheduleDTO s = unwrap(courseClient.getSchedule(b.getScheduleId()), "查排课");
                vo.setCourseName(s.getCourseName());
                vo.setCoachName(s.getCoachName());
                vo.setStartTime(s.getStartTime());
            } catch (Exception ignore) {
                // 排课查不到就不显示课程名，列表照常返回
            }
            try {
                MemberDTO m = unwrap(memberClient.detail(b.getMemberId()), "查会员");
                vo.setMemberName(m.getNickname());
            } catch (Exception ignore) {
                // 会员查不到就留空
            }
            return vo;
        }).toList();
        return PageResult.of(p.getTotal(), list);
    }

    /**
     * 卡余额支付：钱在会员服务的 member_card.balance 里，订单状态在订单服务的 orders 里，
     * 两个库，所以必须走全局事务。扣款成功但改订单失败（或者反过来），都会被一起回滚。
     */
    @Override
    @GlobalTransactional(name = "gym-pay-order", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public Orders payOrder(Long orderId, Long memberId, boolean fail) {
        Orders order = ordersMapper.selectById(orderId);
        if (order == null) {
            throw new BizException("订单不存在，id=" + orderId);
        }
        if (order.getStatus() == null || order.getStatus() != 0) {
            throw new BizException("这单不是待支付状态，不能支付");
        }

        // ① 从会员钱包扣钱（余额是会员级的，不再挑卡）
        System.out.println(">>> [订单] 订单 " + order.getOrderNo() + " 钱包支付 " + order.getTotalAmount());

        // ② 扣余额（会员服务）
        BigDecimal left = unwrap(memberClient.payByWallet(memberId, order.getTotalAmount(), 3, order.getId(), null), "扣款失败");
        System.out.println(">>> [订单] 扣款成功，会员 " + memberId + " 钱包剩余 " + left);

        // ③ 改订单状态（订单服务自己的库）
        order.setStatus(1);
        order.setCardId(null);   // 钱包支付不涉及具体卡，历史字段留空
        order.setPayTime(LocalDateTime.now());
        ordersMapper.updateById(order);
        System.out.println(">>> [订单] 订单 " + order.getOrderNo() + " 已标记为已支付");

        if (fail) {
            throw new BizException("模拟异常：支付最后一步失败（fail=true 触发）");
        }
        return order;
    }

    /**
     * 关闭超时未支付的订单。查询条件里带 status=0，所以已支付/已取消的单不会被二次处理；
     * 每单单独提交（OrderCloser 里带全局事务），一单失败只影响这一单，不会把整批回滚。
     */
    @Override
    public int closeExpiredOrders(Long minutes) {
        long m = minutes == null ? payTimeoutMinutes : minutes;
        if (m < 0) {
            m = 0;
        }
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(m);
        List<Orders> list = ordersMapper.selectList(new LambdaQueryWrapper<Orders>()
                .eq(Orders::getStatus, 0)
                .lt(Orders::getCreateTime, deadline)
                .orderByAsc(Orders::getId)
                .last("limit " + sweepBatch));
        int closed = 0;
        for (Orders o : list) {
            try {
                orderCloser.closeOne(o);
                closed++;
            } catch (Exception e) {
                // 单笔失败（比如商品被删了）记一笔，继续处理下一单
                System.out.println(">>> [订单] 关闭超时订单失败 id=" + o.getId() + "：" + e.getMessage());
            }
        }
        return closed;
    }

    /**
     * 会员自助退款：只允许退自己的单，其它逻辑和店长退款共用。
     * 先校验归属，再走 refundOrder，避免会员传别人订单号把钱退到自己钱包。
     */
    @Override
    @GlobalTransactional(name = "gym-refund-self", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public Orders refundMyOrder(Long orderId, Long memberId) {
        Orders order = ordersMapper.selectById(orderId);
        if (order == null) {
            throw new BizException("订单不存在，id=" + orderId);
        }
        if (memberId == null || !memberId.equals(order.getMemberId())) {
            throw new BizException("这单不是你的，不能申请退款");
        }
        return refundOrder(orderId);
    }

    /**
     * 已支付订单退款。
     *
     * 和"取消"的区别：取消只撤待支付的单（钱还没出去，退库存就完事）；
     * 退款针对已支付的单，得把三件事一起做完——
     *   ① 商品退库（商品服务）
     *   ② 钱退回会员钱包（会员服务，余额挂在 member 上）
     *   ③ 订单状态置 3=已退款（自己的库）
     * 任何一步失败都整体回滚，否则会出现"库存回来了、钱没退"或者"钱退了、单还是已支付"。
     */
    @Override
    @GlobalTransactional(name = "gym-refund-order", rollbackFor = Exception.class)
    @Transactional(rollbackFor = Exception.class)
    public Orders refundOrder(Long orderId) {
        Orders order = ordersMapper.selectById(orderId);
        if (order == null) {
            throw new BizException("订单不存在，id=" + orderId);
        }
        if (order.getStatus() == null || order.getStatus() != 1) {
            throw new BizException("只有已支付的订单可以退款");
        }

        // ① 商品退库
        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, orderId));
        for (OrderItem item : items) {
            unwrap(shopClient.refund(item.getProductId(), item.getNum()), "回库存失败");
        }
        System.out.println(">>> [订单] 退款单 " + order.getOrderNo() + " 已回库存 " + items.size() + " 项");

        // ② 钱退回会员钱包（余额是会员级的，不用管当初是哪张卡付的）
        BigDecimal left = unwrap(memberClient.refundToWallet(order.getMemberId(), order.getTotalAmount(), 5, orderId, null),
                "退款失败");
        System.out.println(">>> [订单] 退款单 " + order.getOrderNo() + " 已退回钱包 "
                + order.getTotalAmount() + "，钱包余额 " + left);

        // ③ 置为已退款
        order.setStatus(3);
        ordersMapper.updateById(order);
        System.out.println(">>> [订单] 退款单 " + order.getOrderNo() + " 状态已置为已退款");
        return order;
    }

    /**
     * 挑一张能付得起这笔钱的卡：有效、余额 >= 金额，取余额最大的那张
     * （钱包改造后已经不使用了，留着作参考；现在的余额挂在 member 上）
     */
    private MemberCardDTO pickCardForAmount(Long memberId, BigDecimal amount) {
        List<MemberCardDTO> cards = unwrap(memberClient.cards(memberId), "查询会员卡失败");
        if (cards == null || cards.isEmpty()) {
            throw new BizException("该会员没有会员卡");
        }
        return cards.stream()
                .filter(c -> c.getStatus() != null && c.getStatus() == 1)
                .filter(c -> c.getBalance() != null && c.getBalance().compareTo(amount) >= 0)
                .max(Comparator.comparing(MemberCardDTO::getBalance))
                .orElseThrow(() -> new BizException("卡余额不足，请先给会员卡充值（需 "
                        + amount + " 元）"));
    }

    /** 把 Result 拆开：远程调用失败（code != 200）时把服务端的提示原样抛出去 */
    private <T> T unwrap(Result<T> result, String action) {
        if (result == null) {
            throw new BizException(action + "：服务无响应");
        }
        if (result.getCode() == null || result.getCode() != 200) {
            throw new BizException(action + "：" + result.getMessage());
        }
        return result.getData();
    }

    private String genOrderNo() {
        return "GO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + ThreadLocalRandom.current().nextInt(1000, 9999);
    }
}
