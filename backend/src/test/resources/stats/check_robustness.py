# -*- coding: utf-8 -*-
"""RobustnessTest 和 SurveyStatisticsTest（残差、Cramér's V）期望值的独立计算，只用标准库，不依赖项目代码。

运行：python check_robustness.py
约定和被测一致：
- 均值、标准差先按 HALF_UP 舍入到 2 位（统计层显示的值），d = (m条件 - m基线) / sd基线 用舍入后的值算，显示时再舍入到 2 位。
- 比例以作答人数为基数，Δ 用未舍入的比例算，单位是百分点，显示时舍入到 1 位。
- 卡方 p 值：df=1 时 erfc(sqrt(x/2))，df=2 时 e^(-x/2)。
- 调整后标准化残差 r = (O - E) / sqrt(E (1 - 行合计/N) (1 - 列合计/N))，舍入到 2 位；Cramér's V = sqrt(x² / (N (min(行,列) - 1)))，舍入到 3 位。
"""
import math
from decimal import Decimal, ROUND_HALF_UP
from fractions import Fraction


def rnd(value, digits):
    exp = Decimal(1).scaleb(-digits)
    return float(Decimal(repr(float(value))).quantize(exp, rounding=ROUND_HALF_UP))


def mean(xs):
    return sum(xs) / len(xs)


def sd(xs):
    m = mean(xs)
    return math.sqrt(sum((x - m) ** 2 for x in xs) / (len(xs) - 1)) if len(xs) > 1 else None


def numeric_case(name, base, cond):
    mb, sb, mc = rnd(mean(base), 2), rnd(sd(base), 2), rnd(mean(cond), 2)
    d = (mc - mb) / sb if sb else None
    verdict = ("insufficient" if len(cond) < 10 else
               ("stable" if mc == mb else "changed") if not sb else
               "stable" if abs(d) < 0.2 else "shifted" if abs(d) < 0.5 else "changed")
    print(f"{name}: base n={len(base)} mean={mb} sd={sb} | cond n={len(cond)} mean={mc} "
          f"d={d!r}->{rnd(d, 2) if d is not None else None} {verdict}")


def option_case(name, labels, base_counts, base_n, cond_counts, cond_n):
    """结论题：Δ≥10 变化较大；Δ≥5 时首选项变了也算变化较大；Δ<5 稳定。背景题只看 Δ。"""
    top_b = {l for l, c in zip(labels, base_counts) if c == max(base_counts) and c > 0}
    top_c = {l for l, c in zip(labels, cond_counts) if c == max(cond_counts) and c > 0}
    deltas = [(Fraction(c, cond_n) - Fraction(b, base_n)) * 100 for b, c in zip(base_counts, cond_counts)]
    worst = max(range(len(labels)), key=lambda i: abs(deltas[i]))
    delta = float(abs(deltas[worst]))
    if cond_n < 10:
        verdict = background = "insufficient"
    else:
        verdict = ("changed" if delta >= 10 or (top_b != top_c and delta >= 5) else
                   "shifted" if delta >= 5 else "stable")
        background = "changed" if delta >= 10 else "shifted" if delta >= 5 else "stable"
    print(f"{name}: top {sorted(top_b)} -> {sorted(top_c)} maxDelta={labels[worst]} "
          f"{float(deltas[worst])!r}->{rnd(float(deltas[worst]), 1)} 结论 {verdict} / 背景题 {background}")


def chi(table):
    rows = [sum(r) for r in table]
    cols = [sum(c) for c in zip(*table)]
    n = sum(rows)
    x = sum(Fraction(table[i][j] - Fraction(rows[i] * cols[j], n)) ** 2 / Fraction(rows[i] * cols[j], n)
            for i in range(len(rows)) for j in range(len(cols)))
    df = (len(rows) - 1) * (len(cols) - 1)
    xf = float(x)
    p = math.erfc(math.sqrt(xf / 2)) if df == 1 else math.exp(-xf / 2)
    v = math.sqrt(xf / (n * (min(len(rows), len(cols)) - 1)))
    residuals = []
    for i in range(len(rows)):
        line = []
        for j in range(len(cols)):
            e = rows[i] * cols[j] / n
            line.append(rnd((table[i][j] - e) / math.sqrt(e * (1 - rows[i] / n) * (1 - cols[j] / n)), 2))
        residuals.append(line)
    return n, xf, df, p, rnd(v, 3), residuals


def crosstab_case(name, table):
    n, x, df, p, v, residuals = chi(table)
    print(f"{name}: n={n} x2={x!r}->{rnd(x, 2)} df={df} p={p!r} sig={p < 0.05} V={v} r={residuals}")


print("== 数值结果（均值，d） ==")
twos, fours = [2] * 20, [4] * 20
numeric_case("N1 排除 2 份 2 分", fours + twos, fours + [2] * 18)
numeric_case("N2 排除 8 份 2 分", fours + twos, fours + [2] * 12)
numeric_case("N3 排除 14 份 2 分", fours + twos, fours + [2] * 6)
numeric_case("N4 只剩 5 份", fours + twos, [4] * 5)
numeric_case("N5 sd=0", [3] * 20, [3] * 18)
numeric_case("渠道 A（15 份 4 分）", [4] * 15 + [2] * 12 + [3] * 3, [4] * 15)
numeric_case("渠道 B（12 份 2 分）", [4] * 15 + [2] * 12 + [3] * 3, [2] * 12)

print("== 选项结果（首选项，Δ 百分点） ==")
option_case("O1 首选项变了", ["a", "b", "c"], [12, 10, 8], 30, [8, 10, 8], 26)
option_case("O2 Δ≥5", ["a", "b", "c"], [20, 10, 10], 40, [16, 10, 10], 36)
option_case("O3 Δ≥10", ["a", "b", "c"], [30, 10, 10], 50, [18, 10, 10], 38)
option_case("O4 稳定", ["a", "b", "c"], [20, 10, 10], 40, [19, 10, 10], 39)
# 多选：10×[a,b]、5×[c]、5×[a]，排除 5×[a]，基数是作答人数
option_case("M1 多选并列", ["a", "b", "c"], [15, 10, 5], 20, [10, 10, 5], 15)
option_case("T1 一人之差并列", ["x", "y"], [11, 10], 21, [10, 10], 20)
option_case("T2 首选项变了但 Δ<5", ["a", "b", "c"], [11, 10, 9], 30, [9, 10, 9], 28)
option_case("G1 背景题和结论同一分布", ["x", "y"], [38, 30], 68, [30, 30], 60)
# 演示问卷：年级按来源分渠道（SQL 统计的人数）
option_case("年级 课程群", ["大一", "大二", "大三", "大四", "研究生"], [15, 9, 10, 14, 14], 62, [8, 5, 6, 8, 8], 35)
option_case("年级 朋友圈", ["大一", "大二", "大三", "大四", "研究生"], [15, 9, 10, 14, 14], 62, [7, 4, 2, 6, 6], 25)

print("== 交叉表（卡方、调整残差、Cramér's V） ==")
crosstab_case("B1 基线", [[20, 10], [10, 20]])
crosstab_case("B1 排除 1 份", [[19, 10], [10, 20]])
crosstab_case("B1 排除 8 份", [[12, 10], [10, 20]])
crosstab_case("R 基线", [[30, 15], [15, 30]])
crosstab_case("R 条件", [[5, 15], [15, 5]])
crosstab_case("E 基线", [[15, 15], [15, 15]])
crosstab_case("E 条件",[[15, 5], [5, 15]])
crosstab_case("统计层 df2", [[20, 15, 25], [30, 35, 15]])
