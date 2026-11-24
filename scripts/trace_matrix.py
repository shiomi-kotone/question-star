"""追溯矩阵（NFR-07、NFR-10）：由功能编号生成从需求到用例、页面、接口、代码和测试的矩阵。

只用 Python 标准库。在项目根目录运行：

    python scripts/trace_matrix.py           # 重新生成 docs/追溯矩阵.md
    python scripts/trace_matrix.py --check   # 不写文件；有未知编号或矩阵过期时退出码为 1

规则：
- 需求：docs/功能清单.md 里的每一行编号。
- 用例：docs/领域模型.md 的“用例和功能编号”表；只写模块前缀表示整个模块。
- 页面：docs/页面清单.md 的页面行里提到的编号。
- 接口：docs/接口约定.md 里以 HTTP 方法开头的行提到的编号。
- 代码：backend/src/main、frontend/src（不含 .spec.ts）、frontend/scripts 和 scripts（不含 test_*.py）里写明了编号的文件。
  脚本也算代码：追溯矩阵、量表录入、协议校验都是脚本实现的。
- 测试：backend/src/test、frontend/src 的 .spec.ts 和 scripts 里的 test_*.py 写明了编号的文件。
编号的简写会展开：“ABC-06、08” 是 ABC-06 和 ABC-08，“ABC-11～13” 是 ABC-11 到 ABC-13（这里用不存在的前缀举例，免得本文件被算成这些功能的代码）。
矩阵只统计写明了编号的地方，没写编号的实现不会被算进去，所以它同时是一份“哪里该补编号”的清单。
"""

import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUTPUT = os.path.join(ROOT, 'docs', '追溯矩阵.md')
MAX_NAMES = 3


def read(*parts):
    with open(os.path.join(ROOT, *parts), encoding='utf-8') as handle:
        return handle.read()


def features():
    """[(编号, 名称, 优先级, 模块标题)]，按清单顺序。"""
    rows = []
    module = ''
    for line in read('docs', '功能清单.md').splitlines():
        heading = re.match(r'^### \d+\. (.+)$', line)
        if heading:
            module = heading.group(1).strip()
        match = re.match(r'^\| ([A-Z]+-\d+) \| ([^|]+) \|[^|]*\| (P\d) \|', line)
        if match:
            rows.append((match.group(1), match.group(2).strip(), match.group(3), module))
    return rows


def expand(text, prefixes):
    """文字里提到的编号，展开简写。prefixes 是清单里出现过的前缀，避免把 UTF-8 之类的字样当成编号。"""
    found = []
    pattern = re.compile(r'\b(' + '|'.join(sorted(prefixes, key=len, reverse=True)) + r')-(\d{1,3})((?:\s*[、,，]\s*\d{1,3}\b(?!\s*[份个天次%]))*)(?:\s*[～~]\s*(?:\1-)?(\d{1,3}))?')
    for match in pattern.finditer(text):
        prefix, first, tail, last = match.group(1), int(match.group(2)), match.group(3), match.group(4)
        width = len(match.group(2))
        numbers = [first]
        if last:
            numbers = list(range(first, int(last) + 1))
        numbers += [int(number) for number in re.findall(r'\d{1,3}', tail or '')]
        found += [f'{prefix}-{number:0{width}d}' for number in numbers]
    return found


def use_cases(ids, prefixes):
    """编号 → 用例名称列表。"""
    mapping = {}
    for line in read('docs', '领域模型.md').splitlines():
        match = re.match(r'^\| (UC\d+ [^|]+) \| ([^|]+) \|$', line)
        if not match:
            continue
        case, spec = match.group(1).strip(), match.group(2)
        covered = set(expand(spec, prefixes))
        for token in re.split(r'[、,，]', spec):
            token = token.strip()
            if token in prefixes:
                covered.update(i for i in ids if i.startswith(token + '-'))
        for feature in covered:
            mapping.setdefault(feature, []).append(case)
    return mapping


def doc_rows(name, row_pattern, label):
    """文档表格里匹配 row_pattern 的行：编号 → 行的标签列表。"""
    return [(label(match), line) for line in read('docs', name).splitlines() for match in [re.match(row_pattern, line)] if match]


def scan(roots, keep):
    files = []
    for root in roots:
        base = os.path.normpath(os.path.join(ROOT, root))
        for folder, _, names in os.walk(base):
            for name in names:
                path = os.path.normpath(os.path.join(folder, name))
                if keep(path):
                    with open(path, encoding='utf-8', errors='replace') as handle:
                        files.append((os.path.relpath(path, ROOT).replace(os.sep, '/'), handle.read()))
    return files


CODE_ROOTS = ['backend/src/main', 'frontend/src', 'frontend/scripts', 'scripts']
TEST_ROOTS = ['backend/src/test', 'frontend/src', 'scripts']


def is_code(path):
    if os.path.basename(path).startswith('test_') or f'{os.sep}node_modules{os.sep}' in path:
        return False
    return path.endswith(('.java', '.ts', '.vue', '.sql', '.py', '.mjs')) and not path.endswith('.spec.ts') and f'{os.sep}test{os.sep}' not in path


def is_test(path):
    if os.path.basename(path).startswith('test_') and path.endswith('.py'):
        return True
    return path.endswith('.spec.ts') or (path.endswith('.java') and f'{os.sep}test{os.sep}' in path)


def short(path):
    return os.path.splitext(os.path.basename(path))[0]


def names(items):
    items = sorted(set(items))
    if not items:
        return '—'
    shown = '、'.join(items[:MAX_NAMES])
    return shown if len(items) <= MAX_NAMES else f'{shown} 等 {len(items)} 个'


def build():
    rows = features()
    ids = [row[0] for row in rows]
    known = set(ids)
    prefixes = {i.split('-')[0] for i in ids}

    cases = use_cases(ids, prefixes)
    pages, apis, code, tests = {}, {}, {}, {}
    unknown = {}

    for page, line in doc_rows('页面清单.md', r'^\| (P-\d+) \| ([^|]+) \|', lambda m: f'{m.group(1)} {m.group(2).strip()}'):
        for feature in expand(line, prefixes):
            pages.setdefault(feature, []).append(page)
    for api, line in doc_rows('接口约定.md', r'^\| ((?:GET|POST|PUT|PATCH|DELETE)[^|]*) \| `([^`]+)`', lambda m: f'{m.group(1).strip()} {m.group(2)}'):
        for feature in expand(line, prefixes):
            apis.setdefault(feature, []).append(api)
    for path, text in scan(CODE_ROOTS, lambda p: is_code(p)):
        for feature in set(expand(text, prefixes)):
            (code if feature in known else unknown).setdefault(feature, []).append(path)
    for path, text in scan(TEST_ROOTS, lambda p: is_test(p)):
        for feature in set(expand(text, prefixes)):
            (tests if feature in known else unknown).setdefault(feature, []).append(path)

    lines = [
        '# 追溯矩阵',
        '',
        '由 `python scripts/trace_matrix.py` 生成（NFR-07、NFR-10），不要手改。规则见脚本开头的说明。',
        '',
        '矩阵只统计写明了功能编号的地方：用例来自[领域模型](领域模型.md)的“用例和功能编号”表，页面来自[页面清单](页面清单.md)，'
        '接口来自[接口约定](接口约定.md)，代码和测试来自源文件里的编号。没写编号的实现不会被算进去。',
        '',
        '## 汇总',
        '',
        '| 优先级 | 功能数 | 有代码 | 有测试 | 代码和测试都有 |',
        '|---|---|---|---|---|',
    ]
    for priority in ['P0', 'P1', 'P2']:
        chosen = [row[0] for row in rows if row[2] == priority]
        with_code = [i for i in chosen if i in code]
        with_tests = [i for i in chosen if i in tests]
        both = [i for i in chosen if i in code and i in tests]
        lines.append(f'| {priority} | {len(chosen)} | {len(with_code)} | {len(with_tests)} | {len(both)} |')

    gaps = [row for row in rows if row[2] in ('P0', 'P1') and row[0] in code and row[0] not in tests]
    lines += ['', '## 有代码、没有测试写明编号的 P0 和 P1', '']
    lines += [f'- {row[0]} {row[1]}（{names(short(p) for p in code[row[0]])}）' for row in gaps] or ['没有。']

    lines += ['', '## 引用了清单里没有的编号', '']
    lines += [f'- {feature}：{names(unknown[feature])}' for feature in sorted(unknown)] or ['没有。']

    module = None
    for feature, name, priority, title in rows:
        if title != module:
            module = title
            lines += ['', f'## {title}', '', '| 编号 | 功能 | 优先级 | 用例 | 页面 | 接口 | 代码 | 测试 |', '|---|---|---|---|---|---|---|---|']
        case = names(c.split(' ')[0] for c in cases.get(feature, []))
        page = names(p.split(' ')[0] for p in pages.get(feature, []))
        api = f'{len(set(apis[feature]))} 个' if feature in apis else '—'
        source = f'{len(set(code[feature]))} 个文件' if feature in code else '—'
        test = names(short(p) for p in tests.get(feature, []))
        lines.append(f'| {feature} | {name} | {priority} | {case} | {page} | {api} | {source} | {test} |')
    return '\n'.join(lines) + '\n', unknown


def main():
    text, unknown = build()
    if '--check' in sys.argv:
        stale = not os.path.exists(OUTPUT) or read('docs', '追溯矩阵.md') != text
        for feature in sorted(unknown):
            print(f'清单里没有的编号 {feature}：{", ".join(sorted(set(unknown[feature])))}')
        if stale:
            print('docs/追溯矩阵.md 过期了，运行 python scripts/trace_matrix.py 重新生成')
        sys.exit(1 if unknown or stale else 0)
    with open(OUTPUT, 'w', encoding='utf-8', newline='\n') as handle:
        handle.write(text)
    print(f'已生成 docs/追溯矩阵.md；清单里没有的编号 {len(unknown)} 个')


if __name__ == '__main__':
    main()
