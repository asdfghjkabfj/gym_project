package com.apesource.ai.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 炼域智能助手可调用的工具（Function Calling / Tool Calling）。
 * 所有工具都通过 HTTP 调网关（7000），不直接查数据库：
 * 鉴权、角色隔离、限流、归属校验、业务规则全部复用现有微服务链路。
 * 目前只暴露只读工具，写操作（约课/下单/支付/退款）不交给模型直接执行。
 */
@Component
public class GymTools {

    private static final Logger log = LoggerFactory.getLogger(GymTools.class);

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Value("${gym.ai.gateway-url:http://localhost:7000}")
    private String gatewayUrl;

    public GymTools(RestTemplate restTemplate, ObjectMapper objectMapper) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    // ==================== 会员与钱包 ====================

    @Tool(description = "查询当前登录会员自己的信息：昵称、钱包余额、会员卡。cards 是当前可用的卡（状态有效且有剩余次数/不限次）；inactiveCards 是已用完或已失效的历史卡。用户问“我余额多少/我还有几次课/我的会员卡什么时候到期/我是谁”时调用。")
    public Map<String, Object> getMyMembership() {
        try {
            Long uid = requireUid();
            JsonNode member = get("/api/member/" + uid);
            JsonNode wallet = get("/api/member/" + uid + "/wallet");
            JsonNode cards = get("/api/member/" + uid + "/cards");

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("nickname", tx(member, "nickname"));
            if (wallet.isNumber() || wallet.isTextual()) {
                result.put("walletBalance", wallet.asText());
            } else {
                result.put("walletBalance", tx(wallet, "balance"));
            }

            List<Map<String, Object>> activeCards = new ArrayList<>();
            List<Map<String, Object>> inactiveCards = new ArrayList<>();
            if (cards.isArray()) {
                for (JsonNode c : cards) {
                    int remain = c.path("remainCount").asInt(0);
                    int status = c.path("status").asInt(1);
                    boolean usable = status == 1 && (remain < 0 || remain > 0);
                    Map<String, Object> card = new LinkedHashMap<>();
                    card.put("cardId", c.path("id").asLong());
                    card.put("cardName", tx(c, "cardName"));
                    card.put("remainCount", remain);
                    card.put("totalCount", c.path("totalCount").asInt(0));
                    card.put("expireDate", tx(c, "expireDate"));
                    card.put("status", status == 1 ? (remain == 0 ? "已用完" : "有效") : "已失效");
                    (usable ? activeCards : inactiveCards).add(card);
                }
            }
            result.put("cards", activeCards);
            result.put("inactiveCards", inactiveCards);
            return result;
        } catch (Exception e) {
            return failure("查询会员信息", e);
        }
    }

    // ==================== 课程 / 教练 / 排课 ====================

    @Tool(description = "查询炼域健身房的课程列表，可按课程名关键词、难度（1初级 2中级 3高级）、最高单节价格筛选。返回课程 id、课程名、难度、时长（分钟）、单节价格、简介。用户问“有什么课/推荐减脂课/课程多少钱”时调用。")
    public Map<String, Object> listCourses(
            @ToolParam(required = false, description = "课程名或简介关键词，例如：减脂、普拉提、康复；不传查全部") String keyword,
            @ToolParam(required = false, description = "难度：1-初级，2-中级，3-高级；不传不限") Integer difficulty,
            @ToolParam(required = false, description = "最高单节价格（元），例如 200；不传不限") Double maxPrice) {
        try {
            JsonNode data = get("/api/course/list");
            List<Map<String, Object>> courses = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode c : data) {
                    if (!matchKeyword(keyword, tx(c, "name"), tx(c, "intro"))) continue;
                    if (difficulty != null && c.path("difficulty").asInt() != difficulty) continue;
                    double price = c.path("price").asDouble(0);
                    if (maxPrice != null && price > maxPrice) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("courseId", c.path("id").asLong());
                    item.put("name", tx(c, "name"));
                    item.put("difficulty", difficultyText(c.path("difficulty").asInt(1)));
                    item.put("durationMin", c.path("duration").asInt(45));
                    item.put("price", c.path("price").asText());
                    item.put("intro", tx(c, "intro"));
                    courses.add(item);
                }
            }
            return okList("courses", courses, "当前没有符合条件的课程");
        } catch (Exception e) {
            return failure("查询课程", e);
        }
    }

    @Tool(description = "查询健身教练列表，可按专长关键词筛选（例如：减脂、增肌、康复、体态）。返回教练 id、姓名、专长、简介。用户问“有哪些教练/谁擅长增肌/推荐教练”时调用。")
    public Map<String, Object> listCoaches(
            @ToolParam(required = false, description = "专长或姓名关键词，例如：减脂、增肌；不传查全部") String specialty) {
        try {
            JsonNode data = get("/api/course/coach/list");
            List<Map<String, Object>> coaches = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode c : data) {
                    if (c.path("status").asInt(1) != 1) continue;
                    if (!matchKeyword(specialty, tx(c, "name"), tx(c, "specialty"), tx(c, "intro"))) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("coachId", c.path("id").asLong());
                    item.put("name", tx(c, "name"));
                    item.put("specialty", tx(c, "specialty"));
                    item.put("intro", tx(c, "intro"));
                    coaches.add(item);
                }
            }
            return okList("coaches", coaches, "当前没有符合条件的教练");
        } catch (Exception e) {
            return failure("查询教练", e);
        }
    }

    @Tool(description = "查询未来可预约的私教排课，可按课程名、教练名、日期（yyyy-MM-dd）筛选。返回排课 id、课程名、教练名、开课时间、时长、价格、剩余名额。用户问“明天/这周有什么课/某教练什么时候有课/还有名额吗”时调用。")
    public Map<String, Object> listSchedules(
            @ToolParam(required = false, description = "课程名关键词，例如：减脂、增肌、普拉提；不传不限") String courseName,
            @ToolParam(required = false, description = "教练姓名关键词，例如：张教练、李教练；不传不限") String coachName,
            @ToolParam(required = false, description = "开课日期，格式 yyyy-MM-dd，例如 2026-12-22；不传不限日期") String date) {
        try {
            JsonNode data = get("/api/course/schedule/list");
            List<Map<String, Object>> schedules = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode s : data) {
                    int capacity = s.path("capacity").asInt(0);
                    int booked = s.path("booked").asInt(0);
                    int remaining = Math.max(capacity - booked, 0);
                    int status = s.path("status").asInt(1);
                    if (status == 0 || status == 2 || status == 3 || remaining <= 0) continue;
                    if (!matchKeyword(courseName, tx(s, "courseName"))) continue;
                    if (!matchKeyword(coachName, tx(s, "coachName"))) continue;
                    String startTime = normalizeTime(tx(s, "startTime"));
                    if (StringUtils.hasText(date) && (startTime == null || !startTime.startsWith(date.trim()))) continue;

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("scheduleId", s.path("id").asLong());
                    item.put("courseName", tx(s, "courseName"));
                    item.put("coachName", tx(s, "coachName"));
                    item.put("startTime", startTime);
                    item.put("durationMin", s.path("duration").asInt(0));
                    item.put("price", s.path("price").asText());
                    item.put("remaining", remaining);
                    schedules.add(item);
                    if (schedules.size() >= 12) break;
                }
            }
            return okList("schedules", schedules, "当前没有可预约的排课（可能排课日期已过或暂未开放）");
        } catch (Exception e) {
            return failure("查询排课", e);
        }
    }

    // ==================== 商城 ====================

    @Tool(description = "查询健身商城在售商品，可按关键词、分类、最高价格筛选。返回商品 id、名称、分类、价格、库存、简介。用户问“有什么健身餐/蛋白粉多少钱/有什么补剂/库存还有吗”时调用。")
    public Map<String, Object> listProducts(
            @ToolParam(required = false, description = "商品名称或描述关键词，例如：鸡胸肉、蛋白粉、摇摇杯；不传查全部") String keyword,
            @ToolParam(required = false, description = "分类：1-健身餐，2-补剂，3-周边；不传查全部") Integer category,
            @ToolParam(required = false, description = "最高价格（元），例如 100；不传不限") Double maxPrice) {
        try {
            String path = "/api/shop/product/list" + (category != null ? "?category=" + category : "");
            JsonNode data = get(path);
            List<Map<String, Object>> products = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode p : data) {
                    if (!matchKeyword(keyword, tx(p, "name"), tx(p, "description"))) continue;
                    double price = p.path("price").asDouble(0);
                    if (maxPrice != null && price > maxPrice) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("productId", p.path("id").asLong());
                    item.put("name", tx(p, "name"));
                    item.put("category", categoryText(p.path("category").asInt(0)));
                    item.put("price", p.path("price").asText());
                    item.put("stock", p.path("stock").asInt(0));
                    item.put("description", tx(p, "description"));
                    products.add(item);
                    if (products.size() >= 12) break;
                }
            }
            return okList("products", products, "当前没有符合条件的在售商品");
        } catch (Exception e) {
            return failure("查询商品", e);
        }
    }

    // ==================== 订单 / 预约 ====================

    @Tool(description = "查询当前登录会员自己的订单列表，可按状态筛选。返回订单 id、订单号、金额、状态、下单时间。用户问“我的订单/待支付的单/我买过什么”时调用。")
    public Map<String, Object> getMyOrders(
            @ToolParam(required = false, description = "订单状态：0-待支付，1-已支付，2-已取消，3-已退款；不传查全部") Integer status) {
        try {
            JsonNode data = get("/api/order/list");
            List<Map<String, Object>> orders = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode o : data) {
                    int st = o.path("status").asInt(0);
                    if (status != null && st != status) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("orderId", o.path("id").asLong());
                    item.put("orderNo", tx(o, "orderNo"));
                    item.put("totalAmount", o.path("totalAmount").asText());
                    item.put("status", orderStatusText(st));
                    item.put("createTime", normalizeTime(tx(o, "createTime")));
                    orders.add(item);
                    if (orders.size() >= 10) break;
                }
            }
            return okList("orders", orders, "当前没有符合条件的订单");
        } catch (Exception e) {
            return failure("查询订单", e);
        }
    }

    @Tool(description = "查询某笔订单的商品明细（商品名、单价、数量、小计）。用户问“某订单里买了什么/订单明细”时调用，订单 id 从 getMyOrders 返回结果中获取。")
    public Map<String, Object> getOrderItems(
            @ToolParam(description = "订单 id，可从 getMyOrders 的结果中获得") Long orderId) {
        try {
            if (orderId == null) throw new IllegalArgumentException("缺少订单 id");
            JsonNode data = get("/api/order/" + orderId + "/items");
            List<Map<String, Object>> items = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode it : data) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("productName", tx(it, "productName"));
                    item.put("price", it.path("price").asText());
                    item.put("num", it.path("num").asInt());
                    item.put("amount", it.path("amount").asText());
                    items.add(item);
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("orderId", orderId);
            result.put("items", items);
            if (items.isEmpty()) result.put("tip", "该订单没有商品明细");
            return result;
        } catch (Exception e) {
            return failure("查询订单明细", e);
        }
    }

    @Tool(description = "查询当前登录会员自己的课程预约列表，可按状态筛选。返回预约 id、课程名、教练名、开课时间、预约状态、扣费方式。用户问“我约了什么课/我的预约”时调用。")
    public Map<String, Object> getMyBookings(
            @ToolParam(required = false, description = "预约状态：0-待上课，1-已完成，2-已取消；不传查全部") Integer status) {
        try {
            JsonNode bookings = get("/api/order/booking/list");
            JsonNode allSchedules = get("/api/course/schedule/list?all=true");
            Map<Long, JsonNode> scheduleMap = new HashMap<>();
            if (allSchedules.isArray()) {
                for (JsonNode s : allSchedules) {
                    scheduleMap.put(s.path("id").asLong(), s);
                }
            }

            List<Map<String, Object>> list = new ArrayList<>();
            if (bookings.isArray()) {
                for (JsonNode b : bookings) {
                    int st = b.path("status").asInt(0);
                    if (status != null && st != status) continue;
                    long scheduleId = b.path("scheduleId").asLong();
                    JsonNode s = scheduleMap.get(scheduleId);
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("bookingId", b.path("id").asLong());
                    item.put("courseName", s == null ? "未知课程" : tx(s, "courseName"));
                    item.put("coachName", s == null ? null : tx(s, "coachName"));
                    item.put("startTime", s == null ? null : normalizeTime(tx(s, "startTime")));
                    item.put("status", bookingStatusText(st));
                    String payAmount = b.path("payAmount").asText("0");
                    item.put("payType", b.path("payAmount").asDouble(0) > 0 ? "钱包支付 ¥" + payAmount : "次卡扣次");
                    list.add(item);
                    if (list.size() >= 10) break;
                }
            }
            return okList("bookings", list, "当前没有符合条件的预约");
        } catch (Exception e) {
            return failure("查询预约", e);
        }
    }

    // ==================== 训练 ====================

    @Tool(description = "查询训练计划列表，可按关键词筛选（例如：增肌、四分化、塑形、私教）。返回计划 id、标题、简介、标签、节奏、预计时长、教练、训练日数、动作数、是否正在练。用户问“推荐训练计划/有哪些计划”时调用。")
    public Map<String, Object> listTrainingPlans(
            @ToolParam(required = false, description = "计划标题/简介/标签关键词，例如：增肌、塑形、私教；不传查全部") String keyword) {
        try {
            JsonNode data = get("/api/training/plan/list");
            List<Map<String, Object>> plans = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode p : data) {
                    if (!matchKeyword(keyword, tx(p, "title"), tx(p, "subtitle"), tx(p, "tags"), tx(p, "coach"))) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("planId", p.path("id").asLong());
                    item.put("title", tx(p, "title"));
                    item.put("subtitle", tx(p, "subtitle"));
                    item.put("tags", textList(p.path("tags")));
                    item.put("rhythm", tx(p, "rhythm"));
                    item.put("durationMin", p.path("durationMin").asInt(0));
                    item.put("coach", tx(p, "coach"));
                    item.put("dayCount", p.path("dayCount").asInt(0));
                    item.put("actionCount", p.path("actionCount").asInt(0));
                    item.put("selected", p.path("selected").asBoolean(false));
                    plans.add(item);
                }
            }
            return okList("plans", plans, "当前没有符合条件的训练计划");
        } catch (Exception e) {
            return failure("查询训练计划", e);
        }
    }

    @Tool(description = "查询当前登录会员正在使用的训练计划详情（计划名、节奏、今天是周期第几天、今天的训练主题、是否休息日、各训练日安排）。用户问“我今天练什么/我的训练计划”时调用。")
    public Map<String, Object> getMyTrainingPlan() {
        try {
            JsonNode data = get("/api/training/my-plan");
            Map<String, Object> result = new LinkedHashMap<>();
            if (data == null || data.isNull() || data.isMissingNode()) {
                result.put("success", true);
                result.put("selected", false);
                result.put("tip", "当前还没有选择训练计划");
                return result;
            }
            result.put("success", true);
            result.put("selected", true);
            result.put("planId", data.path("id").asLong());
            result.put("title", tx(data, "title"));
            result.put("subtitle", tx(data, "subtitle"));
            result.put("rhythm", tx(data, "rhythm"));
            result.put("coach", tx(data, "coach"));
            result.put("startDate", tx(data, "startDate"));
            result.put("todayDayNo", data.path("todayDayNo").asInt(0));
            result.put("todayTitle", tx(data, "todayTitle"));
            result.put("todayRest", data.path("todayRest").asBoolean(false));

            List<Map<String, Object>> days = new ArrayList<>();
            JsonNode dayNodes = data.path("days");
            if (dayNodes.isArray()) {
                for (JsonNode d : dayNodes) {
                    Map<String, Object> day = new LinkedHashMap<>();
                    day.put("dayNo", d.path("dayNo").asInt());
                    day.put("title", tx(d, "title"));
                    day.put("isRest", d.path("isRest").asInt(0) == 1 || d.path("isRest").asBoolean(false));
                    if (d.path("actions").isArray()) day.put("actionCount", d.path("actions").size());
                    days.add(day);
                }
            }
            result.put("days", days);
            return result;
        } catch (Exception e) {
            return failure("查询我的训练计划", e);
        }
    }

    @Tool(description = "查询训练动作库及动作要点，可按动作名关键词或部位筛选。部位可选：胸、背、腿、肩、手臂、核心。返回动作名、部位、器械、动作要点。用户问“杠铃卧推怎么做/练背有什么动作/动作要点”时调用。")
    public Map<String, Object> getActionGuide(
            @ToolParam(required = false, description = "动作名关键词，例如：杠铃卧推、深蹲、划船；不传时按部位列出") String keyword,
            @ToolParam(required = false, description = "部位：胸/背/腿/肩/手臂/核心；不传不限") String part) {
        try {
            String path = "/api/training/action/list" + (StringUtils.hasText(part) ? "?part=" + enc(part.trim()) : "");
            JsonNode data = get(path);
            List<Map<String, Object>> actions = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode a : data) {
                    if (!matchKeyword(keyword, tx(a, "name"), tx(a, "intro"))) continue;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("actionId", a.path("id").asLong());
                    item.put("name", tx(a, "name"));
                    item.put("part", tx(a, "part"));
                    item.put("equipment", tx(a, "equipment"));
                    item.put("intro", tx(a, "intro"));
                    actions.add(item);
                    if (actions.size() >= 8) break;
                }
            }
            return okList("actions", actions, "当前没有符合条件的动作");
        } catch (Exception e) {
            return failure("查询动作要点", e);
        }
    }

    @Tool(description = "查询当前登录会员的训练复盘统计：累计训练次数/天数/组数/总容量、本月数据、近 7 天训练次数、最近训练日期、常用动作排行。用户问“我这周练了多少/我的训练数据/训练复盘”时调用。")
    public Map<String, Object> getTrainingStats() {
        try {
            JsonNode data = get("/api/training/stats");
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("totalCount", data.path("totalCount").asInt(0));
            result.put("totalDays", data.path("totalDays").asInt(0));
            result.put("totalSets", data.path("totalSets").asInt(0));
            result.put("totalReps", data.path("totalReps").asInt(0));
            result.put("totalVolume", data.path("totalVolume").asText("0"));
            result.put("monthCount", data.path("monthCount").asInt(0));
            result.put("monthVolume", data.path("monthVolume").asText("0"));
            result.put("weekCount", data.path("weekCount").asInt(0));
            result.put("lastTrainDate", tx(data, "lastTrainDate"));

            List<Map<String, Object>> topActions = new ArrayList<>();
            JsonNode tops = data.path("topActions");
            if (tops.isArray()) {
                for (JsonNode t : tops) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("name", tx(t, "name"));
                    item.put("part", tx(t, "part"));
                    item.put("sets", t.path("sets").asInt(0));
                    item.put("maxWeight", t.path("maxWeight").asText());
                    topActions.add(item);
                    if (topActions.size() >= 5) break;
                }
            }
            result.put("topActions", topActions);

            List<Map<String, Object>> week = new ArrayList<>();
            JsonNode weekNodes = data.path("week");
            if (weekNodes.isArray()) {
                for (JsonNode d : weekNodes) {
                    int count = d.path("count").asInt(0);
                    if (count <= 0) continue;
                    Map<String, Object> day = new LinkedHashMap<>();
                    day.put("date", tx(d, "date"));
                    day.put("count", count);
                    day.put("volume", d.path("volume").asText());
                    week.add(day);
                }
            }
            result.put("activeDaysThisWeek", week);
            if (result.get("totalCount").equals(0)) {
                result.put("tip", "还没有已完成的训练记录");
            }
            return result;
        } catch (Exception e) {
            return failure("查询训练统计", e);
        }
    }

    @Tool(description = "查询当前登录会员最近已完成的训练记录，返回训练标题、日期、时长、完成组数、总容量。用户问“我最近练了什么/上次训练是什么时候”时调用。")
    public Map<String, Object> listTrainingRecords(
            @ToolParam(required = false, description = "返回条数，1-10，默认 5") Integer limit) {
        try {
            int n = limit == null ? 5 : Math.max(1, Math.min(limit, 10));
            JsonNode data = get("/api/training/record/list?limit=" + n);
            List<Map<String, Object>> records = new ArrayList<>();
            if (data.isArray()) {
                for (JsonNode r : data) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("recordId", r.path("id").asLong());
                    item.put("title", tx(r, "title"));
                    item.put("planTitle", tx(r, "planTitle"));
                    item.put("trainDate", tx(r, "trainDate"));
                    item.put("durationMin", r.path("durationMin").asInt(0));
                    item.put("totalSets", r.path("totalSets").asInt(0));
                    item.put("totalVolume", r.path("totalVolume").asText("0"));
                    records.add(item);
                }
            }
            return okList("records", records, "还没有已完成的训练记录");
        } catch (Exception e) {
            return failure("查询训练记录", e);
        }
    }

    // ==================== 内部工具方法 ====================

    private JsonNode get(String path) {
        String token = ToolContextHolder.token();
        if (!StringUtils.hasText(token)) {
            throw new IllegalStateException("未登录，请先登录");
        }
        HttpHeaders headers = new HttpHeaders();
        // controller 透传过来的 Authorization 已经带 "Bearer " 前缀，不能再用 setBearerAuth 二次拼接
        if (token.regionMatches(true, 0, "Bearer ", 0, 7)) {
            headers.set(HttpHeaders.AUTHORIZATION, token);
        } else {
            headers.setBearerAuth(token);
        }
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        try {
            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    gatewayUrl + path, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
            JsonNode body = resp.getBody();
            if (body == null) {
                throw new IllegalStateException("服务返回为空");
            }
            int code = body.path("code").asInt(-1);
            if (code != 200) {
                throw new IllegalStateException(body.path("message").asText("请求失败"));
            }
            return body.path("data");
        } catch (RestClientResponseException e) {
            String msg = e.getResponseBodyAsString();
            try {
                JsonNode err = objectMapper.readTree(msg);
                if (err != null && err.hasNonNull("message")) {
                    msg = err.get("message").asText();
                }
            } catch (Exception ignored) {
                // 响应不是标准 JSON 时保留原文
            }
            throw new IllegalStateException(msg);
        }
    }

    private Long requireUid() {
        Long uid = ToolContextHolder.userId();
        if (uid == null) {
            throw new IllegalStateException("未登录，请先登录");
        }
        return uid;
    }

    private Map<String, Object> okList(String key, List<Map<String, Object>> list, String emptyTip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("count", list.size());
        result.put(key, list);
        if (list.isEmpty()) {
            result.put("tip", emptyTip);
        }
        return result;
    }

    private Map<String, Object> failure(String action, Exception e) {
        log.warn("[GymTools] {}失败：{}", action, e.getMessage());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        String msg = e.getMessage();
        if (!StringUtils.hasText(msg)) msg = e.getClass().getSimpleName();
        result.put("error", action + "失败：" + msg);
        return result;
    }

    private boolean matchKeyword(String keyword, String... texts) {
        if (!StringUtils.hasText(keyword)) return true;
        String k = keyword.trim().toLowerCase();
        for (String t : texts) {
            if (t != null && t.toLowerCase().contains(k)) return true;
        }
        return false;
    }

    private String tx(JsonNode node, String field) {
        if (node == null) return null;
        JsonNode v = node.path(field);
        return (v.isMissingNode() || v.isNull()) ? null : v.asText();
    }

    private List<String> textList(JsonNode arr) {
        List<String> list = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) list.add(n.asText());
        }
        return list;
    }

    private String normalizeTime(String time) {
        if (!StringUtils.hasText(time)) return time;
        String t = time.replace('T', ' ');
        return t.length() > 16 ? t.substring(0, 16) : t;
    }

    private String difficultyText(int d) {
        return switch (d) {
            case 1 -> "初级";
            case 2 -> "中级";
            case 3 -> "高级";
            default -> "未知";
        };
    }

    private String categoryText(int c) {
        return switch (c) {
            case 1 -> "健身餐";
            case 2 -> "补剂";
            case 3 -> "周边";
            default -> "其他";
        };
    }

    private String orderStatusText(int s) {
        return switch (s) {
            case 0 -> "待支付";
            case 1 -> "已支付";
            case 2 -> "已取消";
            case 3 -> "已退款";
            default -> "未知状态";
        };
    }

    private String bookingStatusText(int s) {
        return switch (s) {
            case 0 -> "待上课";
            case 1 -> "已完成";
            case 2 -> "已取消";
            default -> "未知状态";
        };
    }

    private String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}