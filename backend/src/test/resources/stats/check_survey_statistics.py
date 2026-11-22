# -*- coding: utf-8 -*-
"""SurveyStatisticsTest 期望值的独立计算，只用标准库，不依赖项目代码。

运行：python check_survey_statistics.py
舍入和被测约定一致：对 double 的最短十进制表示做 HALF_UP。
卡方 p 值用偶数自由度的闭式解：df=2 时 e^(-x/2)，df=4 时 e^(-x/2)(1+x/2)。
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
    return math.sqrt(sum((x - m) ** 2 for x in xs) / (len(xs) - 1))


def median(xs):
    s = sorted(xs)
    n = len(s)
    return s[n // 2] if n % 2 else (s[n // 2 - 1] + s[n // 2]) / 2


def describe(name, xs):
    print(f"{name}: n={len(xs)} mean={mean(xs)!r}->{rnd(mean(xs), 2)} "
          f"sd={sd(xs)!r}->{rnd(sd(xs), 2)} median={rnd(median(xs), 2)} "
          f"min={rnd(min(xs), 2)} max={rnd(max(xs), 2)}")


def percent(count, base):
    return rnd(count * 100.0 / base, 1)


def expected_cells(table):
    rows = [sum(r) for r in table]
    cols = [sum(c) for c in zip(*table)]
    total = sum(rows)
    return [[Fraction(r * c, total) for c in cols] for r in rows]


def chi_square(table):
    exp = expected_cells(table)
    return float(sum(Fraction(o) ** 2 / e - 2 * o + e
                     for row_o, row_e in zip(table, exp)
                     for o, e in zip(row_o, row_e)))


def p_value(x, df):
    if df == 2:
        return math.exp(-x / 2)
    if df == 4:
        return math.exp(-x / 2) * (1 + x / 2)
    raise ValueError("只用偶数自由度 2、4 的闭式解")


def low_share(table):
    exp = expected_cells(table)
    cells = [e for row in exp for e in row]
    low = sum(1 for e in cells if e < 5)
    return low, len(cells), Fraction(low, len(cells)) > Fraction(1, 5)


def crosstab(name, table):
    df = (len(table) - 1) * (len(table[0]) - 1)
    x = chi_square(table)
    p = p_value(x, df)
    low, cells, flag = low_share(table)
    print(f"{name}: x2={x!r}->{rnd(x, 2)} df={df} p={p!r} sig={p < 0.05} "
          f"low={low}/{cells} lowExpected={flag}")
    for row in table:
        total = sum(row)
        print("   rowPercent", [percent(c, total) for c in row])


def low_only(name, table):
    low, cells, flag = low_share(table)
    exp = expected_cells(table)
    print(f"{name}: low={low}/{cells} lowExpected={flag} "
          f"expected={[[float(e) for e in r] for r in exp]}")


print("== 分题统计 ==")
print("single 2/4,1/4,1/4:", percent(2, 4), percent(1, 4), percent(1, 4))
print("single 2/3,1/3:", percent(2, 3), percent(1, 3))
print("multiple base=4, 3,2,1:", percent(3, 4), percent(2, 4), percent(1, 4))
print("yes_no 2/3,1/3:", percent(2, 3), percent(1, 3))
describe("likert [1,2,2,3,4,5]", [1, 2, 2, 3, 4, 5])
print("likert 百分比 1/6,2/6:", percent(1, 6), percent(2, 6))
describe("number [3,1.5,4,10,2.5]", [3, 1.5, 4, 10, 2.5])
describe("choice score [1,3,3,5]", [1, 3, 3, 5])
describe("matrix r1 [1,5,2]", [1, 5, 2])
describe("matrix r2 [2,2]", [2, 2])
print("matrix r1 1/3:", percent(1, 3))

nps = [10, 9, 9, 8, 7, 6, 0]
pro = sum(1 for v in nps if v >= 9)
det = sum(1 for v in nps if v <= 6)
describe("nps", nps)
print(f"nps: promoters={pro} passives={len(nps) - pro - det} detractors={det} "
      f"score={rnd((pro - det) * 100.0 / len(nps), 1)}")
print("nps [0,1,9]:", rnd((1 - 2) * 100.0 / 3, 1))

print("== 交叉分析 ==")
crosstab("df2", [[20, 15, 25], [30, 35, 15]])
crosstab("df2-不显著", [[10, 11, 9], [11, 10, 9]])
crosstab("df4", [[12, 8, 10], [9, 14, 7], [11, 6, 13]])

print("== lowExpected 边界 ==")
crosstab("恰好20%", [[10, 12, 8, 11, 3], [10, 8, 12, 9, 5]])
crosstab("30%", [[5, 5, 5, 4, 1], [20, 20, 20, 16, 4]])
low_only("期望恰好为5", [[5, 5, 5, 5, 5], [20, 20, 20, 20, 20]])
