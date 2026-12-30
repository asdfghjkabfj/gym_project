package com.apesource.order.mq;

/**
 * 超时关单用到的 MQ 名字，集中放一处，避免字符串在三个文件里各写一遍、改一个漏一个。
 *
 * 注意这里只服务「订单超时关闭」这一个场景，不是通用 MQ 基础设施——
 * 别的服务目前不需要发消息，所以没往 gym-common 里放。
 */
public final class MqConstants {

    private MqConstants() {
    }

    /** 主题：订单相关消息都走这一条通道 */
    public static final String TOPIC_ORDER = "gym-order-topic";

    /** 标签：到点该检查这单要不要关了 */
    public static final String TAG_TIMEOUT = "order-timeout";

    /** 生产者组 */
    public static final String GROUP_PRODUCER = "gym-order-producer-group";

    /** 消费者组：超时关单检查 */
    public static final String GROUP_TIMEOUT_CONSUMER = "gym-order-timeout-consumer-group";

    /**
     * 4.x 的 18 个延迟档位（秒）。5.x 才支持任意时间，4.x 只能从这里面挑。
     * 下标 0 空着，让 level 直接当数组下标用：level 1 对应 1 秒，level 18 对应 2 小时。
     */
    public static final long[] DELAY_SECONDS = {
            0,
            1, 5, 10, 30,                 // 1-4
            60, 120, 180, 240, 300, 360, 420, 480, 540, 600,  // 5-14：1~10 分钟
            1200, 1800,                   // 15-16：20、30 分钟
            3600, 7200                    // 17-18：1、2 小时
    };

    /**
     * 给定还差多少秒到期，挑一个「不早于这个时间」的最小档位。
     *
     * 为什么要挑最小的够用档：档位越远，消息在 Broker 的延迟队列里趴得越久，
     * 而 4.x 的延迟消息是「先存到 SCHEDULE_TOPIC，到点再投回真实 topic」，
     * 档位选得越贴近，实际延迟越准。
     *
     * 返回 0 表示剩余时间比最大的 2 小时还长——那就没辙了，调用方自己决定要不要发。
     */
    public static int pickDelayLevel(long remainSeconds) {
        for (int level = 1; level < DELAY_SECONDS.length; level++) {
            if (DELAY_SECONDS[level] >= remainSeconds) {
                return level;
            }
        }
        return 0;
    }
}