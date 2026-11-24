"""一条命令生成完整演示数据（OPS-02）。

登录后请后端新建一份“演示：大学生使用生成式 AI 学习情况调查”并发布，建两个公开链接和一个 30 人的名单链接，
写进一批模拟答卷（按两周铺开，含中途离开、正在填写和不同意参与的人）和一个配额。
答卷由发布前空跑的模拟器生成，走的是和正式提交相同的校验。只写进这份新建的问卷，不碰已有的问卷。

只用 Python 标准库。密码在提示时输入（也可以从管道传入第一行），不出现在命令行和输出里。

用法（先启动数据库和后端）：
    python scripts/demo/seed_demo.py --user 你的用户名
    python scripts/demo/seed_demo.py --user 你的用户名 --count 200 --seed 42 --base http://127.0.0.1:8088

用完把演示问卷移入回收站，再在回收站里彻底删除即可。
"""

import argparse
import getpass
import http.cookiejar
import json
import sys
import urllib.error
import urllib.request


def call(opener, base, method, path, body=None):
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
    request = urllib.request.Request(base.rstrip("/") + "/api/v1" + path, data=data, method=method)
    request.add_header("Accept", "application/json")
    if data is not None:
        request.add_header("Content-Type", "application/json; charset=utf-8")
    try:
        with opener.open(request, timeout=120) as response:
            text = response.read().decode("utf-8")
            return json.loads(text) if text else None
    except urllib.error.HTTPError as error:
        try:
            message = json.loads(error.read().decode("utf-8", "replace")).get("message", "")
        except ValueError:
            message = ""
        raise SystemExit(f"{method} {path} 失败：HTTP {error.code} {message}".strip()) from None
    except urllib.error.URLError as error:
        raise SystemExit(f"连不上 {base}：{error.reason}。先运行 pwsh scripts/db-start.ps1，再启动后端") from None


def main(argv=None):
    parser = argparse.ArgumentParser(description="生成一份带模拟答卷的演示问卷（OPS-02）")
    parser.add_argument("--user", required=True, help="登录用的用户名")
    parser.add_argument("--base", default="http://127.0.0.1:8088", help="后端地址，默认 http://127.0.0.1:8088")
    parser.add_argument("--count", type=int, default=120, help="模拟答卷数，10～500，默认 120")
    parser.add_argument("--seed", type=int, default=None, help="随机种子，相同的种子生成相同的答卷")
    args = parser.parse_args(argv)

    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    # 交互运行时在提示处输入；从管道传入时（比如自动化测试）读第一行。Windows 的 getpass 不读管道。
    password = getpass.getpass(f"{args.user} 的密码：") if sys.stdin.isatty() else sys.stdin.readline().strip()
    call(opener, args.base, "POST", "/auth/login", {"username": args.user, "password": password})
    del password

    body = {"count": args.count}
    if args.seed is not None:
        body["seed"] = args.seed
    result = call(opener, args.base, "POST", "/demo", body)

    counts = result.get("counts", {})
    print(f"已生成：{result['title']}（问卷编号 {result['surveyId']}）")
    print("答卷：" + "，".join(f"{LABELS.get(key, key)} {value}" for key, value in counts.items()))
    for link in result.get("links", []):
        kind = "名单链接（每人用个人链接，在投放页的“名单”里复制）" if link["channel"] == "roster" else f"/f/{link['code']}"
        print(f"  {link['name']}：{kind}")
    print(f"打开 http://localhost:5173/app/s/{result['surveyId']}/overview 查看；用完移入回收站后彻底删除。")


LABELS = {
    "submitted": "已提交",
    "flagged": "可疑",
    "declined": "不同意参与",
    "dropped": "中途离开",
    "active": "正在填写",
    "stuck": "模拟时卡住（未写入）",
}


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
