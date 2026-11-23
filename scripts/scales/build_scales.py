#!/usr/bin/env python3
"""从官方来源提取量表原文，生成 data/scales/ 下的 JSON（SCL-01、SCL-03）。

项目的硬规则是成熟量表必须对照原文逐字录入，不能凭记忆写，也不能让模型补题。
所以这个脚本里不写任何题目文字：题目全部从下载的原文里解析出来，解析结果对不上就直接报错。

用法：
    python scripts/scales/build_scales.py

RAND SF-36 的网站不接受脚本访问。需要用浏览器打开下面的地址，另存为“网页，仅 HTML”：
    https://www.rand.org/health-care/surveys_tools/mos/36-item-short-form/survey-instrument.html
保存到 data/scales/restricted/sources/rand-sf36-survey.html，再运行一次这个脚本。
"""

from __future__ import annotations

import hashlib
import html
import json
import re
import sys
import urllib.request
import zlib
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PUBLIC = ROOT / "data" / "scales" / "public"
RESTRICTED = ROOT / "data" / "scales" / "restricted"
RAND_SOURCE = RESTRICTED / "sources" / "rand-sf36-survey.html"
TODAY = date.today().isoformat()
BUILDER = "scripts/scales/build_scales.py（自动提取，题目未经人工改动）"

IPIP_KEY = "https://ipip.ori.org/newBigFive5broadKey.htm"
IPIP_50 = "https://ipip.ori.org/New_IPIP-50-item-scale.htm"
IPIP_NEO = "https://ipip.ori.org/newNEOKey.htm"
IPIP_PERMISSION = "https://ipip.ori.org/newPermission.htm"
IPIP_SCORING = "https://ipip.ori.org/newScoringInstructions.htm"
SUS_PRIMARY = "https://en.wikipedia.org/wiki/System_usability_scale"
SUS_SECOND = "https://measuringu.com/sus/"
RAND_PAGE = "https://www.rand.org/health-care/surveys_tools/mos/36-item-short-form/survey-instrument.html"
RAND_TERMS = "https://www.rand.org/health-care/surveys_tools/mos/36-item-short-form/terms.html"
RAND_SCORING = "https://www.rand.org/health-care/surveys_tools/mos/36-item-short-form/scoring.html"

GOLDBERG_1992 = "Goldberg, L. R. (1992). The development of markers for the Big-Five factor structure. Psychological Assessment, 4, 26-42."
GOLDBERG_1999 = (
    "Goldberg, L. R. (1999). A broad-bandwidth, public domain, personality inventory measuring the lower-level facets of "
    "several five-factor models. In I. Mervielde, I. Deary, F. De Fruyt, & F. Ostendorf (Eds.), Personality Psychology in "
    "Europe, Vol. 7 (pp. 7-28). Tilburg University Press."
)
BROOKE_1996 = (
    "Brooke, J. (1996). SUS: A \"quick and dirty\" usability scale. In P. W. Jordan, B. Thomas, B. A. Weerdmeester, & "
    "I. L. McClelland (Eds.), Usability Evaluation in Industry (pp. 189-194). Taylor & Francis."
)
# 条款第 4 条要求印制分发时注明的署名，原话见 terms.html
RAND_CREDIT_LINE = "Developed at RAND as part of the Medical Outcomes Study."
RAND_CREDIT = (
    "Hays, R. D., Sherbourne, C. D., & Mazel, R. M. (1993). The RAND 36-Item Health Survey 1.0. Health Economics, 2(3), 217-227. "
    "Developed at RAND as part of the Medical Outcomes Study."
)


def fetch(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(request, timeout=40) as response:
        return response.read()


def digest(raw: bytes) -> str:
    return hashlib.sha256(raw).hexdigest()[:16]


def cells(markup: str) -> list[str]:
    """按标签切开页面，得到一格一格的文字。"""
    markup = re.sub(r"<(script|style)\b[\s\S]*?</\1>", " ", markup, flags=re.I)
    found = []
    for part in re.split(r"<[^>]+>", markup):
        text = re.sub(r"\s+", " ", html.unescape(part).replace("\xa0", " ")).strip()
        if text:
            found.append(text)
    return found


def is_keyed(cell: str) -> bool:
    return bool(re.fullmatch(r".{0,3}\s*keyed", cell))


def is_plus(cell: str) -> bool:
    return cell.startswith("+")


def write(folder: Path, data: dict) -> None:
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / f"{data['id']}.json"
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    count = len(data.get("items", []))
    print(f"写入 {path.relative_to(ROOT)}（{count} 题）")


def ipip_response_scale() -> dict:
    # 选项文字来自 IPIP 的计分说明页，见 load_ipip_labels。
    return {
        "id": "accuracy5",
        "options": [{"value": index + 1, "label": {"en": label}} for index, label in enumerate(IPIP_LABELS)],
    }


IPIP_LABELS: list[str] = []


def load_ipip_labels() -> None:
    page = html.unescape(re.sub(r"<[^>]+>", " ", fetch(IPIP_SCORING).decode("cp1252", "replace")))
    page = re.sub(r"\s+", " ", page)
    match = re.search(r'response "([^"]+)" is assigned a value of 1, "([^"]+)" a value of 2, "([^"]+)" a 3, "([^"]+)" a 4, and "([^"]+)" a value of 5', page)
    if match is None:
        raise SystemExit("IPIP 计分说明的选项解析失败")
    IPIP_LABELS.extend(label.strip() for label in match.groups())


def keyed_lists(tokens: list[str], start: int) -> tuple[list[tuple[str, bool]], int]:
    """从 start 开始读“+ keyed”和“- keyed”两组题，返回 (题干, 是否反向) 和结束位置。"""
    items: list[tuple[str, bool]] = []
    position = start
    reverse = None
    groups = 0
    while position < len(tokens):
        token = tokens[position]
        if is_keyed(token):
            if groups == 2:
                break
            reverse = not is_plus(token)
            groups += 1
        elif reverse is not None:
            if not re.fullmatch(r"[A-Z][^|]*\.", token):
                break
            items.append((token, reverse))
        position += 1
    return items, position


def license_public(url: str) -> dict:
    return {
        "category": "public_domain",
        "usage": "embed",
        "publicRepoAllowed": True,
        "terms": "IPIP 已进入公共领域，任何人可用于任何目的，无需申请许可。",
        "url": url,
        "checkedAt": TODAY,
    }


def ipip_common(identifier: str, name: dict, abbreviation: str, source: str) -> dict:
    return {
        "schemaVersion": "1.0",
        "id": identifier,
        "version": "1",
        "kind": "instrument",
        "name": name,
        "abbreviation": abbreviation,
        "license": license_public(IPIP_PERMISSION),
        "audience": {"sensitivity": "neutral", "feedbackAllowed": True},
        "transcription": {"status": "verified", "sourceDocument": source, "verifiedBy": BUILDER, "verifiedAt": TODAY},
        "responseScales": [ipip_response_scale()],
    }


def build_ipip_50() -> None:
    raw = fetch(IPIP_KEY)
    tokens = cells(raw.decode("cp1252", "replace"))
    factors = [
        ("Factor I", "extraversion", "外向性", "Extraversion"),
        ("Factor II", "agreeableness", "宜人性", "Agreeableness"),
        ("Factor III", "conscientiousness", "尽责性", "Conscientiousness"),
        ("Factor IV", "emotional_stability", "情绪稳定性", "Emotional Stability"),
        ("Factor V", "intellect", "智力与想象", "Intellect/Imagination"),
    ]
    dimensions, parsed = [], []
    for marker, identifier, zh, en in factors:
        start = next((i for i, token in enumerate(tokens) if token.startswith(marker + " ")), None)
        if start is None:
            raise SystemExit(f"IPIP 页面里找不到 {marker}")
        header = tokens[start + 1]
        alpha = re.search(r"10-item scale \(Alpha = (\.\d+)\)", header)
        items, _ = keyed_lists(tokens, start + 2)
        if alpha is None or len(items) != 10:
            raise SystemExit(f"{marker} 解析失败：{header}，{len(items)} 题")
        dimensions.append({
            "id": identifier,
            "name": {"zh": zh, "en": en},
            "reliability": {"alpha": float(alpha.group(1)), "source": IPIP_KEY},
        })
        parsed.extend((text, reverse, identifier) for text, reverse in items)

    order = sample_order({text for text, _, _ in parsed})
    parsed.sort(key=lambda entry: order[entry[0]])

    source = f"{IPIP_KEY}（sha256 {digest(raw)}，{TODAY} 下载），题序按 {IPIP_50}"
    data = ipip_common(
        "ipip-bfm-50",
        {"zh": "大五人格标记（IPIP 50 题版）", "en": "50-item IPIP representation of the Goldberg (1992) markers for the Big-Five factor structure"},
        "IPIP-BFM-50",
        source,
    )
    data["citation"] = {"original": GOLDBERG_1992, "url": IPIP_KEY}
    data["dimensions"] = dimensions
    data["items"] = [
        {"id": f"q{index + 1}", "text": {"en": text}, "dimension": dimension, "responseScale": "accuracy5", "reverse": reverse}
        for index, (text, reverse, dimension) in enumerate(parsed)
    ]
    data["scoring"] = {"scores": [
        {
            "id": identifier,
            "label": {"zh": zh, "en": en},
            "source": {"dimension": identifier},
            "aggregate": "sum",
            "missing": {"policy": "require_all"},
        }
        for _, identifier, zh, en in factors
    ]}
    write(PUBLIC, data)


def sample_order(expected: set[str]) -> dict[str, int]:
    """用官方 50 题样卷核对题目并取得题序，两边对不上时报错。"""
    tokens = cells(fetch(IPIP_50).decode("utf-16", "replace"))
    order: dict[str, int] = {}
    for index, token in enumerate(tokens):
        number = re.fullmatch(r"(\d{1,2})\.", token)
        if number and index + 1 < len(tokens) and tokens[index + 1] in expected:
            order[tokens[index + 1]] = int(number.group(1))
    if set(order) != expected:
        joined = re.sub(r"\s+", " ", " ".join(tokens))
        for text in expected - set(order):
            match = re.search(r"(\d{1,2})\.\s*" + re.escape(text), joined)
            if match:
                order[text] = int(match.group(1))
    if set(order) != expected:
        raise SystemExit(f"50 题样卷和计分表对不上：{sorted(expected - set(order))[:5]}")
    return order


def build_ipip_facets() -> None:
    raw = fetch(IPIP_NEO)
    tokens = cells(raw.decode("cp1252", "replace"))
    facets = [
        ("C1", "SELF-EFFICACY", "ipip-neo-c1-self-efficacy", "自我效能", "Self-Efficacy"),
        ("C4", "ACHIEVEMENT-STRIVING", "ipip-neo-c4-achievement-striving", "成就追求", "Achievement-Striving"),
        ("C5", "SELF-DISCIPLINE", "ipip-neo-c5-self-discipline", "自律", "Self-Discipline"),
    ]
    for code, title, identifier, zh, en in facets:
        start = next((i for i, token in enumerate(tokens) if re.fullmatch(rf"{code}\s*:\s*{title}\s*", token)), None)
        if start is None:
            raise SystemExit(f"IPIP-NEO 页面里找不到 {code}: {title}")
        alpha = re.search(r"\.(\d+)", tokens[start + 1])
        items, _ = keyed_lists(tokens, start + 2)
        if alpha is None or len(items) != 10:
            raise SystemExit(f"{code} 解析失败：{len(items)} 题")
        data = ipip_common(
            identifier,
            {"zh": f"{zh}（IPIP-NEO {code}）", "en": f"Preliminary IPIP scale measuring a construct similar to NEO-PI-R {code}: {en}"},
            f"IPIP-{code}",
            f"{IPIP_NEO}（sha256 {digest(raw)}，{TODAY} 下载）",
        )
        data["citation"] = {"original": GOLDBERG_1999, "url": IPIP_NEO}
        data["dimensions"] = [{
            "id": "total",
            "name": {"zh": zh, "en": en},
            "reliability": {"alpha": float("0." + alpha.group(1)), "source": IPIP_NEO},
        }]
        data["items"] = [
            {"id": f"q{index + 1}", "text": {"en": text}, "dimension": "total", "responseScale": "accuracy5", "reverse": reverse}
            for index, (text, reverse) in enumerate(items)
        ]
        data["scoring"] = {"scores": [{
            "id": "total",
            "label": {"zh": zh, "en": en},
            "source": {"allItems": True},
            "aggregate": "sum",
            "missing": {"policy": "require_all"},
        }]}
        write(PUBLIC, data)


def build_sus() -> None:
    primary = fetch(SUS_PRIMARY)
    text = re.sub(r"\s+", " ", " ".join(cells(primary.decode("utf-8", "replace"))))
    items = re.findall(r"\b(\d{1,2})\. (I [^◯]+?\.)\s*◯", text)
    statements = [statement for _, statement in items]
    if [int(number) for number, _ in items] != list(range(1, 11)):
        raise SystemExit(f"SUS 解析失败：{[number for number, _ in items]}")
    second = re.sub(r"\s+", " ", " ".join(cells(fetch(SUS_SECOND).decode("utf-8", "replace"))))
    missing = [statement for statement in statements if statement not in second]
    if missing:
        raise SystemExit(f"SUS 两处来源的题目文字不一致：{len(missing)} 题")

    data = {
        "schemaVersion": "1.0",
        "id": "sus",
        "version": "1",
        "kind": "instrument",
        "name": {"zh": "系统可用性量表", "en": "System Usability Scale"},
        "abbreviation": "SUS",
        "citation": {"original": BROOKE_1996, "url": SUS_PRIMARY},
        "license": {
            "category": "free_unrestricted",
            "usage": "embed",
            "publicRepoAllowed": True,
            "terms": "作者允许免费使用，使用时注明出处。",
            "url": SUS_PRIMARY,
            "checkedAt": TODAY,
        },
        "audience": {"sensitivity": "neutral", "feedbackAllowed": True},
        "transcription": {
            "status": "verified",
            "sourceDocument": f"{SUS_PRIMARY}（sha256 {digest(primary)}，{TODAY} 下载），并与 {SUS_SECOND} 逐字比对一致",
            "verifiedBy": BUILDER,
            "verifiedAt": TODAY,
        },
        # 原量表只标注两端的文字，中间三档只有数字。
        "responseScales": [{"id": "agree5", "options": [
            {"value": 1, "label": {"en": "Strongly disagree"}},
            {"value": 2, "label": {"en": "2"}},
            {"value": 3, "label": {"en": "3"}},
            {"value": 4, "label": {"en": "4"}},
            {"value": 5, "label": {"en": "Strongly agree"}},
        ]}],
        "dimensions": [{"id": "usability", "name": {"zh": "可用性", "en": "Usability"}}],
        "items": [
            {"id": f"q{index + 1}", "text": {"en": statement}, "dimension": "usability", "responseScale": "agree5", "reverse": (index + 1) % 2 == 0}
            for index, statement in enumerate(statements)
        ],
        "scoring": {"scores": [{
            "id": "sus",
            "label": {"zh": "SUS 总分", "en": "SUS score"},
            "source": {"allItems": True},
            "aggregate": "sum",
            "missing": {"policy": "require_all"},
            "transform": {"type": "rescale", "to": [0, 100]},
        }]},
    }
    write(PUBLIC, data)


# RAND 计分说明的 Table 1 和 Table 2，是数字和分组，不含题目文字。
RAND_RECODE = {
    (1, 2, 20, 22, 34, 36): [100, 75, 50, 25, 0],
    (3, 4, 5, 6, 7, 8, 9, 10, 11, 12): [0, 50, 100],
    (13, 14, 15, 16, 17, 18, 19): [0, 100],
    (21, 23, 26, 27, 30): [100, 80, 60, 40, 20, 0],
    (24, 25, 28, 29, 31): [0, 20, 40, 60, 80, 100],
    (32, 33, 35): [0, 25, 50, 75, 100],
}
RAND_SCALES = [
    ("physical_functioning", "生理功能", "Physical functioning", [3, 4, 5, 6, 7, 8, 9, 10, 11, 12], 0.93),
    ("role_physical", "生理问题导致的角色受限", "Role limitations due to physical health", [13, 14, 15, 16], 0.84),
    ("role_emotional", "情绪问题导致的角色受限", "Role limitations due to emotional problems", [17, 18, 19], 0.83),
    ("energy_fatigue", "精力与疲劳", "Energy/fatigue", [23, 27, 29, 31], 0.86),
    ("emotional_wellbeing", "情绪健康", "Emotional well-being", [24, 25, 26, 28, 30], 0.90),
    ("social_functioning", "社会功能", "Social functioning", [20, 32], 0.85),
    ("pain", "躯体疼痛", "Pain", [21, 22], 0.78),
    ("general_health", "总体健康", "General health", [1, 33, 34, 35, 36], 0.78),
]


def recode_for(number: int) -> list[int]:
    for numbers, values in RAND_RECODE.items():
        if number in numbers:
            return values
    raise SystemExit(f"第 {number} 题不在计分表里")


def build_rand() -> None:
    if not RAND_SOURCE.exists():
        print(f"跳过 RAND SF-36：还没有 {RAND_SOURCE.relative_to(ROOT)}，保存方法见脚本开头的说明。")
        return
    raw = RAND_SOURCE.read_bytes()
    questions = parse_rand(raw.decode("utf-8", "replace"))
    build_rand_json(questions, raw)


# 只影响排版、不分段的行内标签。RAND 页面用 <strong> 强调题目里的关键词（如 now、past 4 weeks），
# 先去掉这些标签再切分，否则一道题会被切成几段；原文里的空格照旧保留。
INLINE_TAGS = re.compile(r"</?(strong|b|em|i|u|span|a|sup|sub)\b[^>]*>", re.I)


def parse_rand(markup: str) -> dict[int, dict]:
    """问卷有两种排版：题目下面列“1 - 选项”，或者一组题共用表头、每题下面只有数字。
    原文的加粗强调不保留（题目文字是纯文本），词句逐字不变。"""
    tokens = cells(INLINE_TAGS.sub("", markup))
    start = next((i for i, token in enumerate(tokens) if token.startswith("Choose one option")), None)
    if start is None:
        raise SystemExit("保存的 RAND 页面里找不到问卷开头，请确认保存的是问卷页。")
    questions: dict[int, dict] = {}
    current = None
    matrix: list[str] | None = None
    pending: list[str] = []
    # 共用表头的一组题前面有指导语（一句或两句），这组题离开它意思不完整，逐字保留下来
    prompt_parts: list[str] = []
    prompt: str | None = None
    for token in tokens[start + 1:]:
        heading = re.fullmatch(r"(\d{1,2})\.\s+(.+)", token)
        if heading and 1 <= int(heading.group(1)) <= 36:
            if pending:
                matrix, pending = pending, []
            if prompt_parts:
                prompt, prompt_parts = " ".join(prompt_parts), []
            current = int(heading.group(1))
            questions[current] = {"text": heading.group(2).strip(), "labels": [], "matrix": matrix, "prompt": prompt}
            continue
        option = re.fullmatch(r"(\d)\s*-\s*(.+)", token)
        if option and current is not None:
            questions[current]["labels"].append(option.group(2).strip())
            questions[current]["matrix"] = None
            questions[current]["prompt"] = None
            matrix = None
            prompt = None
            continue
        if re.fullmatch(r"\d", token):
            continue
        if current == 36:
            break
        if token.endswith((".", "?", ":")):
            matrix, pending = None, []
            prompt_parts.append(token)
            prompt = None
            continue
        pending.append(token)
    if sorted(questions) != list(range(1, 37)):
        raise SystemExit(f"RAND 问卷解析失败：解析到 {len(questions)} 题")
    return questions


def build_rand_json(questions: dict[int, dict], raw: bytes) -> None:
    scales: list[dict] = []
    items: list[dict] = []
    membership = {number: identifier for identifier, _, _, numbers, _ in RAND_SCALES for number in numbers}
    scale_ids: dict[tuple, str] = {}
    for number in range(1, 37):
        question = questions[number]
        labels = question["labels"] or question["matrix"]
        if not labels:
            raise SystemExit(f"第 {number} 题没有解析到选项")
        recode = recode_for(number)
        if len(labels) != len(recode):
            raise SystemExit(f"第 {number} 题的选项数和计分表不一致")
        key = (tuple(labels), tuple(recode))
        if key not in scale_ids:
            scale_ids[key] = f"r{len(scale_ids) + 1}"
            scales.append({
                "id": scale_ids[key],
                "options": [{"value": index + 1, "label": {"en": label}, "score": recode[index]} for index, label in enumerate(labels)],
            })
        items.append({
            "id": f"q{number}",
            "text": {"en": question["text"]},
            "dimension": membership.get(number, "health_change"),
            "responseScale": scale_ids[key],
        })
    dimensions = [
        {"id": identifier, "name": {"zh": zh, "en": en}, "reliability": {"alpha": alpha, "source": RAND_SCORING}}
        for identifier, zh, en, _, alpha in RAND_SCALES
    ]
    dimensions.append({"id": "health_change", "name": {"zh": "健康变化", "en": "Health change"}})
    prompts: list[dict] = []
    for number in range(1, 37):
        text = questions[number]["prompt"]
        if text is None:
            continue
        if prompts and prompts[-1]["text"]["en"] == text and prompts[-1]["items"][-1] == f"q{number - 1}":
            prompts[-1]["items"].append(f"q{number}")
        else:
            prompts.append({"id": f"p{len(prompts) + 1}", "text": {"en": text}, "items": [f"q{number}"]})
    data = {
        "schemaVersion": "1.0",
        "id": "rand-sf36",
        "version": "1",
        "kind": "instrument",
        "name": {"zh": "RAND 36 项健康调查 1.0", "en": "RAND 36-Item Health Survey 1.0"},
        "abbreviation": "RAND-36",
        "citation": {"original": RAND_CREDIT, "url": RAND_PAGE},
        "license": {
            "category": "terms_required",
            "usage": "embed",
            "publicRepoAllowed": False,
            "terms": "按 RAND 条款使用：修改要明确标注；翻译和使用后果由使用者负责；印制分发时注明由 RAND 在 Medical Outcomes Study 中开发。",
            "url": RAND_TERMS,
            "checkedAt": TODAY,
            "creditLine": RAND_CREDIT_LINE,
        },
        "audience": {"sensitivity": "clinical", "feedbackAllowed": False},
        "transcription": {
            "status": "verified",
            "sourceDocument": f"{RAND_PAGE}（用户保存的页面，sha256 {digest(raw)}）",
            "verifiedBy": BUILDER,
            "verifiedAt": TODAY,
        },
        "responseScales": scales,
        "dimensions": dimensions,
        "items": items,
        "prompts": prompts,
        "scoring": {"scores": [
            {
                "id": identifier,
                "label": {"zh": zh, "en": en},
                "source": {"dimension": identifier},
                "aggregate": "mean",
                "missing": {"policy": "min_answered", "minAnswered": 1},
            }
            for identifier, zh, en, _, _ in RAND_SCALES
        ]},
    }
    write(RESTRICTED, data)


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    load_ipip_labels()
    build_ipip_50()
    build_ipip_facets()
    build_sus()
    build_rand()


if __name__ == "__main__":
    main()
