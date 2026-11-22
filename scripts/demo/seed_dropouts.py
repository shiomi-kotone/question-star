"""制造中途离开的答卷，给水流图（ANA-18）和流失分析（ANA-11）做演示数据。

只用 Python 标准库，只走公开接口，和真实填写者一样：
1. 读公开表单 GET /public/f/{code}，按题组和题目的顺序列出有 code 的题；
2. 读创建者接口 GET /surveys/{id}/responses 里已提交的答卷，作为每道题的取值来源（不编造答案）；
3. 每份开一个新会话（新的 UUID），按题目顺序自动保存前 k 道题的答案后离开，k 随机，可以是 0。

题目顺序是问卷里的静态顺序，没有按跳转和显示条件重放；某道题对这份答卷不可见时，
它的答案会被保存但不影响后端重放，停留题仍由后端按发布快照推算。

用法：
    python scripts/demo/seed_dropouts.py --survey 12 --code abcd2345 --count 20 --dry-run
    python scripts/demo/seed_dropouts.py --survey 12 --code abcd2345 --count 20
"""

import argparse
import json
import random
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid

PAGE_SIZE = 100
MAX_PAGES = 20


def request(base, method, path, body=None, params=None):
    url = base.rstrip("/") + "/api/v1" + path
    if params:
        url += "?" + urllib.parse.urlencode(params)
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Accept", "application/json")
    if data is not None:
        req.add_header("Content-Type", "application/json; charset=utf-8")
    try:
        with urllib.request.urlopen(req, timeout=15) as response:
            text = response.read().decode("utf-8")
            return json.loads(text) if text else None
    except urllib.error.HTTPError as error:
        detail = error.read().decode("utf-8", "replace")
        raise SystemExit(f"{method} {path} 失败：HTTP {error.code} {detail}") from None
    except urllib.error.URLError as error:
        raise SystemExit(f"连不上 {base}：{error.reason}") from None


def ordered_codes(definition):
    """按问卷里的题组和题目顺序，列出可作答的题的 code。"""
    codes = []
    for block in definition.get("blocks", []):
        for item in block.get("items", []):
            code = item.get("code")
            if code and code not in codes:
                codes.append(code)
    return codes


def answer_pool(base, survey_id):
    """已提交答卷里每道题出现过的答案。"""
    pool = {}
    for page in range(1, MAX_PAGES + 1):
        result = request(base, "GET", f"/surveys/{survey_id}/responses", params={"page": page, "pageSize": PAGE_SIZE})
        items = result.get("items", [])
        for row in items:
            if row.get("state") not in ("submitted", "flagged"):
                continue
            for code, value in (row.get("answers") or {}).items():
                if value is not None and value != "" and value != [] and value != {}:
                    pool.setdefault(code, []).append(value)
        if len(items) < PAGE_SIZE:
            break
    return pool


def plan(codes, pool, rng):
    """取前 k 道有取值来源的题，k 在 0 到题数之间随机。"""
    usable = [code for code in codes if code in pool]
    k = rng.randint(0, len(usable))
    return {code: rng.choice(pool[code]) for code in usable[:k]}


def main():
    parser = argparse.ArgumentParser(description="通过公开接口制造中途离开的答卷（ANA-18 演示数据）")
    parser.add_argument("--base", default="http://localhost:8088", help="后端地址，默认 http://localhost:8088")
    parser.add_argument("--survey", type=int, required=True, help="问卷 id，用来读已有答卷")
    parser.add_argument("--code", required=True, help="填写码（投放短码）")
    parser.add_argument("--count", type=int, default=10, help="制造多少份，默认 10")
    parser.add_argument("--seed", type=int, default=None, help="随机种子，便于复现")
    parser.add_argument("--dry-run", action="store_true", help="只打印计划，不创建会话、不保存答案")
    args = parser.parse_args()

    if args.count < 0:
        raise SystemExit("--count 不能是负数")
    rng = random.Random(args.seed)

    form = request(args.base, "GET", f"/public/f/{urllib.parse.quote(args.code)}")
    if form.get("status") != "open":
        raise SystemExit(f"这份问卷现在不接受答卷（status = {form.get('status')}）")
    codes = ordered_codes(form["definition"])
    pool = answer_pool(args.base, args.survey)
    usable = [code for code in codes if code in pool]
    print(f"问卷“{form.get('title')}”：{len(codes)} 道可作答的题，其中 {len(usable)} 道在已提交答卷里有取值。")
    if not usable:
        print("没有可用的取值来源，生成的答卷都会一题未答。")

    for index in range(1, args.count + 1):
        answers = plan(codes, pool, rng)
        token = str(uuid.uuid4())
        summary = "、".join(answers) if answers else "（一题未答）"
        if args.dry_run:
            print(f"[{index}] 计划会话 {token}：保存前 {len(answers)} 题 {summary}")
            continue
        request(args.base, "POST", f"/public/f/{urllib.parse.quote(args.code)}/sessions", {"clientToken": token, "hidden": {}})
        if answers:
            request(args.base, "PUT", f"/public/sessions/{token}", {"answers": answers})
        print(f"[{index}] 已创建 {token}：保存前 {len(answers)} 题后离开")

    if args.dry_run:
        print("dry-run：没有写入任何数据。")
    else:
        print("完成。30 分钟后这些答卷才会从“填写中”变成“流失”。")


if __name__ == "__main__":
    sys.exit(main())
