package com.wenqu.core.runtime;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 按 key 计数的滑动窗口限流，用于回执码的查询、撤回、续答和发码（FIL-14、FIL-15）。
 * 只放在内存里，重启清零；最多记住 maxKeys 个 key，满了先清掉过期的，再淘汰最久没出现的。
 */
public final class RateLimiter {

    private final int limit;
    private final Duration window;
    private final int maxKeys;
    private final Clock clock;
    /** 按访问顺序排列，最久没出现的在最前面。 */
    private final LinkedHashMap<String, Deque<Instant>> hits = new LinkedHashMap<>(16, 0.75f, true);

    public RateLimiter(int limit, Duration window, int maxKeys, Clock clock) {
        if (limit < 1 || window.isNegative() || window.isZero() || maxKeys < 1) {
            throw new IllegalArgumentException("限流参数必须为正");
        }
        this.limit = limit;
        this.window = window;
        this.maxKeys = maxKeys;
        this.clock = clock;
    }

    /** 允许时返回放行；不允许时返回还要等多久，不计入这一次。 */
    public synchronized Decision tryAcquire(String key) {
        Instant now = clock.instant();
        Deque<Instant> times = hits.get(key);
        if (times == null) {
            makeRoom(now);
            times = new ArrayDeque<>();
            hits.put(key, times);
        }
        expire(times, now);
        if (times.size() >= limit) {
            Duration wait = Duration.between(now, times.peekFirst().plus(window));
            return new Decision(false, wait.isNegative() ? Duration.ZERO : wait);
        }
        times.addLast(now);
        return new Decision(true, Duration.ZERO);
    }

    /**
     * 只看不记：现在再来一次会不会超限。用于只按失败次数计数的场合（访问密码，DST-07）：
     * 先 peek，超限就拒绝（密码对不对都不看），验证失败后再 tryAcquire 记一次。
     */
    public synchronized Decision peek(String key) {
        Deque<Instant> times = hits.get(key);
        if (times == null) {
            return new Decision(true, Duration.ZERO);
        }
        Instant now = clock.instant();
        expire(times, now);
        if (times.size() >= limit) {
            Duration wait = Duration.between(now, times.peekFirst().plus(window));
            return new Decision(false, wait.isNegative() ? Duration.ZERO : wait);
        }
        return new Decision(true, Duration.ZERO);
    }

    /** 当前记住的 key 数，供测试检查内存上限。 */
    public synchronized int size() {
        return hits.size();
    }

    private void expire(Deque<Instant> times, Instant now) {
        Instant cutoff = now.minus(window);
        while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
            times.removeFirst();
        }
    }

    private void makeRoom(Instant now) {
        if (hits.size() < maxKeys) {
            return;
        }
        Iterator<Map.Entry<String, Deque<Instant>>> it = hits.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Instant> times = it.next().getValue();
            expire(times, now);
            if (times.isEmpty()) {
                it.remove();
            }
        }
        // 还是满的：淘汰最久没出现的 key。被淘汰的 key 会重新计数，这是内存上限的代价。
        it = hits.entrySet().iterator();
        while (hits.size() >= maxKeys && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    /** retryAfter 向上取整到秒后可以直接放进 Retry-After 头。 */
    public record Decision(boolean allowed, Duration retryAfter) {

        public long retryAfterSeconds() {
            long seconds = retryAfter.toSeconds() + (retryAfter.toNanosPart() > 0 ? 1 : 0);
            return allowed ? seconds : Math.max(seconds, 1);
        }
    }
}
