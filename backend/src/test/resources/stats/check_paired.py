"""PairedComparisonTest 的期望值，独立于 Java 代码算出（只用标准库）。

不完全贝塔函数和 t 分布的双侧 p 抄自 repro/reproduce.py；t 临界值用二分法反解。运行：python check_paired.py
"""
import math


def log_beta(a, b):
    return math.lgamma(a) + math.lgamma(b) - math.lgamma(a + b)


def beta_cf(a, b, x):
    tiny = 1e-300
    c, d = 1.0, 1.0 - (a + b) * x / (a + 1.0)
    d = 1.0 / (d if abs(d) > tiny else tiny)
    h = d
    for m in range(1, 1000):
        m2 = 2 * m
        aa = m * (b - m) * x / ((a + m2 - 1) * (a + m2))
        d = 1.0 + aa * d
        d = 1.0 / (d if abs(d) > tiny else tiny)
        c = 1.0 + aa / c
        c = c if abs(c) > tiny else tiny
        h *= d * c
        aa = -(a + m) * (a + b + m) * x / ((a + m2) * (a + m2 + 1))
        d = 1.0 + aa * d
        d = 1.0 / (d if abs(d) > tiny else tiny)
        c = 1.0 + aa / c
        c = c if abs(c) > tiny else tiny
        delta = d * c
        h *= delta
        if abs(delta - 1.0) < 1e-15:
            break
    return h


def beta_inc(a, b, x):
    if x <= 0:
        return 0.0
    if x >= 1:
        return 1.0
    front = math.exp(a * math.log(x) + b * math.log(1 - x) - log_beta(a, b))
    if x < (a + 1) / (a + b + 2):
        return front * beta_cf(a, b, x) / a
    return 1.0 - front * beta_cf(b, a, 1 - x) / b


def t_two_sided(t, df):
    return beta_inc(df / 2.0, 0.5, df / (df + t * t))


def t_critical(df, alpha=0.05):
    low, high = 0.0, 100.0
    for _ in range(200):
        mid = (low + high) / 2
        if t_two_sided(mid, df) > alpha:
            low = mid
        else:
            high = mid
    return (low + high) / 2


def paired(name, pre, post):
    diffs = [b - a for a, b in zip(pre, post)]
    n = len(diffs)
    m = sum(diffs) / n
    sd = math.sqrt(sum((d - m) ** 2 for d in diffs) / (n - 1))
    se = sd / math.sqrt(n)
    t = m / se
    p = t_two_sided(abs(t), n - 1)
    crit = t_critical(n - 1)
    print(f"{name}: n={n} preMean={sum(pre) / n:.4f} postMean={sum(post) / n:.4f} diff={m:.4f} sd={sd:.4f} "
          f"t={t:.4f} df={n - 1} p={p:.6f} ci=({m - crit * se:.4f}, {m + crit * se:.4f}) dz={m / sd:.4f}")
    return p


a = paired("A", [3, 2, 4, 1, 3], [4, 4, 4, 4, 4])
c = paired("C", [5, 4, 3, 4, 5, 2], [4, 4, 4, 4, 3, 3])
# Holm：两个能检验的结果，小的乘 2，大的乘 1，再取累计最大值
small, large = sorted([a, c])
print(f"Holm: {min(1, 2 * small):.6f}, {max(min(1, 2 * small), min(1, large)):.6f}")
