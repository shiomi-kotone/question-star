"""问渠可复现包的核对脚本（RPT-10）。

只用 Python 标准库（3.8 及以上），不需要安装任何东西。在解压后的目录里运行：

    python reproduce.py

它做三件事：
1. 核对 manifest.json 里每个文件的 SHA-256，确认包没有被改过；
2. 读 analysis_columns.csv（每份答卷在各项统计里用到的值），把分题统计、交叉表卡方、组间比较和相关分析重新算一遍；
3. 和 analysis.json 里问渠页面上的结果逐项比对，全部一致时退出码为 0，否则为 1。

统计方法和问渠后端一致：标准差用 n−1；卡方检验去掉全零的行和列；两组用 Welch t 检验，三组及以上用 Welch 方差分析
（有组内标准差为 0 时用经典方差分析）；斯皮尔曼相关是对平均秩求皮尔逊相关，p 值用 t 近似，多对的 p 值先保留 4 位小数再做 Holm 校正。
比对时把复算结果按页面的位数四舍五入，允许最后一位差 1（不同语言浮点求和的顺序不同）。
"""

import csv
import hashlib
import json
import math
import os
import sys
from decimal import ROUND_HALF_UP, Decimal

HERE = os.path.dirname(os.path.abspath(__file__))


# ---------- 读文件 ----------

def path(name):
    return os.path.join(HERE, name)


def load_rows():
    with open(path('analysis_columns.csv'), encoding='utf-8-sig', newline='') as handle:
        return list(csv.DictReader(handle))


def check_manifest():
    with open(path('manifest.json'), encoding='utf-8') as handle:
        manifest = json.load(handle)
    problems = []
    for name, expected in manifest['files'].items():
        with open(path(name), 'rb') as handle:
            actual = hashlib.sha256(handle.read()).hexdigest()
        if actual != expected:
            problems.append(name)
    return len(manifest['files']), problems


# ---------- 数值工具 ----------

def rnd(value, digits):
    """和 Java 的 BigDecimal.valueOf(x).setScale(digits, HALF_UP) 相同。"""
    if value is None:
        return None
    return float(Decimal(repr(value)).quantize(Decimal(1).scaleb(-digits), rounding=ROUND_HALF_UP))


def mean(values):
    return sum(values) / len(values)


def variance(values):
    m = mean(values)
    return sum((x - m) ** 2 for x in values) / (len(values) - 1)


def numbers(rows, column):
    return [float(row[column]) for row in rows if row.get(column, '') != '']


def log_beta(a, b):
    return math.lgamma(a) + math.lgamma(b) - math.lgamma(a + b)


def beta_cf(a, b, x):
    """不完全贝塔函数的连分式（Lentz 方法）。"""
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
    """正则化不完全贝塔函数 I_x(a, b)。"""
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


def f_upper(f, df1, df2):
    return beta_inc(df2 / 2.0, df1 / 2.0, df2 / (df2 + df1 * f))


def gamma_q(a, x):
    """正则化上不完全伽马函数 Q(a, x)，卡方检验的 p = Q(df/2, x/2)。"""
    if x <= 0:
        return 1.0
    if x < a + 1:
        term = total = 1.0 / a
        n = a
        for _ in range(1000):
            n += 1
            term *= x / n
            total += term
            if abs(term) < abs(total) * 1e-15:
                break
        return 1.0 - total * math.exp(-x + a * math.log(x) - math.lgamma(a))
    tiny = 1e-300
    b = x + 1 - a
    c = 1 / tiny
    d = 1 / b
    h = d
    for i in range(1, 1000):
        an = -i * (i - a)
        b += 2
        d = an * d + b
        d = d if abs(d) > tiny else tiny
        c = b + an / c
        c = c if abs(c) > tiny else tiny
        d = 1 / d
        delta = d * c
        h *= delta
        if abs(delta - 1) < 1e-15:
            break
    return math.exp(-x + a * math.log(x) - math.lgamma(a)) * h


# ---------- 各种核对 ----------

def numeric(check, rows):
    values = numbers(rows, check['column'])
    n = len(values)
    return {
        'n': n,
        'mean': rnd(mean(values), 2) if n else None,
        'sd': rnd(math.sqrt(variance(values)), 2) if n > 1 else None,
    }, {'n': 0, 'mean': 2, 'sd': 2}


def options(check, rows):
    cells = [row[check['column']] for row in rows if row.get(check['column'], '') != '']
    counts = {value: 0 for value in check['expected']['counts']}
    for cell in cells:
        chosen = json.loads(cell) if check['kind'] == 'multi' else [cell]
        for value in set(chosen):
            if value in counts:
                counts[value] += 1
    return {'answered': len(cells), 'counts': counts}, {'answered': 0, 'counts': 0}


def nps(check, rows):
    values = numbers(rows, check['column'])
    promoters = sum(1 for x in values if x >= 9)
    detractors = sum(1 for x in values if x <= 6)
    return {'score': rnd((promoters - detractors) * 100.0 / len(values), 1) if values else None}, {'score': 1}


def crosstab(check, rows):
    row_values, column_values = check['rowValues'], check['columnValues']
    table = [[0] * len(column_values) for _ in row_values]
    n = 0
    for row in rows:
        r, c = row.get(check['row'], ''), row.get(check['column'], '')
        if r in row_values and c in column_values:
            table[row_values.index(r)][column_values.index(c)] += 1
            n += 1
    table = [line for line in table if sum(line) > 0]
    keep = [j for j in range(len(column_values)) if any(line[j] for line in table)]
    table = [[line[j] for j in keep] for line in table]
    result = {'n': n, 'chiSquare': None, 'df': None, 'pValue': None}
    if len(table) >= 2 and len(table[0]) >= 2:
        total = sum(map(sum, table))
        row_totals = [sum(line) for line in table]
        column_totals = [sum(line[j] for line in table) for j in range(len(table[0]))]
        chi = sum((table[i][j] - row_totals[i] * column_totals[j] / total) ** 2 / (row_totals[i] * column_totals[j] / total)
                  for i in range(len(table)) for j in range(len(table[0])))
        df = (len(table) - 1) * (len(table[0]) - 1)
        result.update({'chiSquare': rnd(chi, 2), 'df': df, 'pValue': gamma_q(df / 2.0, chi / 2.0)})
    return result, {'n': 0, 'chiSquare': 2, 'df': 0, 'pValue': 'p'}


def welch_anova(groups):
    k = len(groups)
    weights = [len(g) / variance(g) for g in groups]
    means = [mean(g) for g in groups]
    total = sum(weights)
    center = sum(w * m for w, m in zip(weights, means)) / total
    between = sum(w * (m - center) ** 2 for w, m in zip(weights, means))
    lam = sum((1 - w / total) ** 2 / (len(g) - 1) for w, g in zip(weights, groups))
    f = (between / (k - 1)) / (1 + 2.0 * (k - 2) / (k * k - 1) * lam)
    df2 = (k * k - 1) / (3 * lam)
    return f, k - 1, df2


def classic_anova(groups):
    k = len(groups)
    everything = [x for g in groups for x in g]
    grand = mean(everything)
    between = sum(len(g) * (mean(g) - grand) ** 2 for g in groups)
    within = sum(variance(g) * (len(g) - 1) for g in groups)
    df1, df2 = k - 1, len(everything) - k
    return (between / df1) / (within / df2), df1, df2


def compare(check, rows):
    order = [group['value'] for group in check['expected']['groups']]
    data = {value: [] for value in order}
    for row in rows:
        group, value = row.get(check['group'], ''), row.get(check['outcome'], '')
        if group in data and value != '':
            data[group].append(float(value))
    groups = [{'value': value, 'n': len(data[value]), 'mean': rnd(mean(data[value]), 2) if data[value] else None} for value in order]
    result = {'groups': groups, 'method': None, 'statistic': None, 'df': None, 'df1': None, 'df2': None, 'pValue': None}
    tested = [data[value] for value in order if len(data[value]) >= 2]
    if len(tested) >= 2 and not all(variance(g) == 0 for g in tested):
        low = min(tested, key=mean)
        high = max((g for g in tested if g is not low), key=mean)
        if len(tested) == 2:
            vl, vh = variance(low) / len(low), variance(high) / len(high)
            t = (mean(high) - mean(low)) / math.sqrt(vl + vh)
            df = (vl + vh) ** 2 / (vl ** 2 / (len(low) - 1) + vh ** 2 / (len(high) - 1))
            result.update({'method': 'welch_t', 'statistic': rnd(t, 3), 'df': rnd(df, 2), 'pValue': t_two_sided(t, df)})
        else:
            zero = any(variance(g) == 0 for g in tested)
            f, df1, df2 = classic_anova(tested) if zero else welch_anova(tested)
            result.update({'method': 'anova' if zero else 'welch_anova', 'statistic': rnd(f, 3), 'df1': rnd(df1, 2), 'df2': rnd(df2, 2),
                           'pValue': f_upper(f, df1, df2)})
    return result, {'groups': 2, 'method': 0, 'statistic': 3, 'df': 2, 'df1': 2, 'df2': 2, 'pValue': 'p'}


def ranks(values):
    order = sorted(range(len(values)), key=lambda i: values[i])
    result = [0.0] * len(values)
    i = 0
    while i < len(order):
        j = i
        while j + 1 < len(order) and values[order[j + 1]] == values[order[i]]:
            j += 1
        for k in range(i, j + 1):
            result[order[k]] = (i + j) / 2.0 + 1
        i = j + 1
    return result


def pearson(x, y):
    mx, my = mean(x), mean(y)
    sxy = sum((a - mx) * (b - my) for a, b in zip(x, y))
    sxx = sum((a - mx) ** 2 for a in x)
    syy = sum((b - my) ** 2 for b in y)
    return sxy / math.sqrt(sxx * syy)


def holm(ps):
    order = sorted(range(len(ps)), key=lambda i: ps[i])
    adjusted, running, m = [None] * len(ps), 0.0, len(ps)
    for rank, index in enumerate(order):
        running = max(running, min(1.0, (m - rank) * ps[index]))
        adjusted[index] = running
    return adjusted


def correlation(check, rows):
    spearman = check['method'] == 'spearman'
    pairs = []
    for expected in check['expected']['pairs']:
        a, b = expected['a'], expected['b']
        complete = [(float(row[a]), float(row[b])) for row in rows if row.get(a, '') != '' and row.get(b, '') != '']
        n = len(complete)
        pair = {'n': n, 'r': None, 'p': None, 'pAdjusted': None}
        x, y = [c[0] for c in complete], [c[1] for c in complete]
        if n >= 3 and len(set(x)) > 1 and len(set(y)) > 1:
            r = pearson(ranks(x), ranks(y)) if spearman else pearson(x, y)
            pair['r'] = rnd(r, 3)
            if n >= 10:
                p = 0.0 if abs(r) >= 1 else t_two_sided(r * math.sqrt((n - 2) / (1 - r * r)), n - 2)
                pair['p'] = rnd(p, 4)
        pairs.append(pair)
    tested = [i for i, expected in enumerate(check['expected']['pairs']) if expected['tested'] and pairs[i]['p'] is not None]
    for i, value in zip(tested, holm([pairs[i]['p'] for i in tested])):
        pairs[i]['pAdjusted'] = rnd(value, 4)
    return {'pairs': pairs}, {'pairs': {'n': 0, 'r': 3, 'p': 4, 'pAdjusted': 4}}


KINDS = {'numeric': numeric, 'options': options, 'multi': options, 'nps': nps, 'crosstab': crosstab, 'compare': compare, 'correlation': correlation}
LABELS = {'numeric': '均值和标准差', 'options': '计数', 'multi': '多选计数', 'nps': '净推荐值', 'crosstab': '卡方检验', 'compare': '组间检验',
          'correlation': '相关系数和 Holm 校正'}


# ---------- 比对 ----------

def same(expected, actual, digits):
    if expected is None or actual is None:
        return expected is None and actual is None
    if digits == 'p':
        return abs(expected - actual) <= max(1e-6, 1e-4 * abs(expected))
    if isinstance(expected, str):
        return expected == actual
    return abs(float(expected) - float(actual)) <= 10 ** -digits * 1.0001


def compare_values(prefix, expected, actual, digits, mismatches):
    """逐项比对，返回比对了多少个数字。"""
    count = 0
    if isinstance(expected, dict):
        for key, value in expected.items():
            if key in ('value', 'a', 'b', 'tested'):
                continue
            rule = digits.get(key, 0) if isinstance(digits, dict) else digits
            count += compare_values(f'{prefix}.{key}', value, (actual or {}).get(key), rule, mismatches)
        return count
    if isinstance(expected, list):
        for index, value in enumerate(expected):
            other = actual[index] if actual and index < len(actual) else None
            count += compare_values(f'{prefix}[{index}]', value, other, digits, mismatches)
        return count
    if not same(expected, actual, digits):
        mismatches.append(f'{prefix}：页面 {expected}，复算 {actual}')
    return 1


def main():
    try:
        sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    except AttributeError:
        pass
    with open(path('analysis.json'), encoding='utf-8') as handle:
        analysis = json.load(handle)
    files, broken = check_manifest()
    print(f"问卷：{analysis['survey']['title']}（{analysis['survey']['versions']}）")
    print(f"答卷：{analysis['n']} 份；筛选：{analysis['scope']['filter'] or '无'}；排除可疑答卷：{'是' if analysis['scope']['excludeFlagged'] else '否'}")
    print(f"生成时间：{analysis['generatedAt']}")
    if broken:
        print(f"文件完整性：{len(broken)} 个文件和清单不符：{'、'.join(broken)}")
    else:
        print(f'文件完整性：{files} 个文件的 SHA-256 都和清单一致')
    rows = load_rows()
    failed, numbers_checked = 0, 0
    for check in analysis['checks']:
        actual, digits = KINDS[check['kind']](check, rows)
        mismatches = []
        numbers_checked += compare_values(check['id'], check['expected'], actual, digits, mismatches)
        name = f"{check['id']}（{LABELS[check['kind']]}）"
        if mismatches:
            failed += 1
            print(f'不一致  {name}')
            for line in mismatches:
                print(f'        {line}')
        else:
            print(f'一致    {name}')
    total = len(analysis['checks'])
    if failed or broken:
        print(f'结果：{total} 项里有 {failed} 项不一致' + ('，文件和清单不符' if broken else ''))
        sys.exit(1)
    print(f'结果：全部 {total} 项一致（共比对 {numbers_checked} 个数字）')


if __name__ == '__main__':
    main()
