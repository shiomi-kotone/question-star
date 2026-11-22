#!/usr/bin/env python3
"""用结构相同、文字是占位符的页面测试 RAND 问卷的解析，不包含原题。"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from build_scales import parse_rand  # noqa: E402


def page() -> str:
    parts = ["<main><p>Choose one option for each questionnaire item.</p>"]
    for number in (1, 2):
        parts.append(f"<p>{number}. Listed question {number}</p>")
        parts += [f"<p>{value} - Choice {value}</p>" for value in range(1, 6)]
    parts.append("<p>Intro sentence about the following items?</p><table><tr><td></td><td>Head A</td><td>Head B, more</td><td>Head C</td></tr>")
    for number in range(3, 13):
        parts.append(f"<tr><td>{number}. Matrix question {number}</td><td>1</td><td>2</td><td>3</td></tr>")
    parts.append("</table><p>Second intro about problems:</p><table><tr><td></td><td>Yes</td><td>No</td></tr>")
    for number in range(13, 20):
        parts.append(f"<tr><td>{number}. Yes no question {number}</td><td>1</td><td>2</td></tr>")
    parts.append("</table>")
    for number in (20, 21, 22):
        parts.append(f"<p>{number}. Another listed {number}</p>")
        parts += [f"<p>{value} - Option {value}</p>" for value in range(1, 6 + (number == 21))]
    parts.append("<p>How much of the time during the past 4 weeks...</p><table><tr><td></td>" + "".join(f"<td>Time {i}</td>" for i in range(6)) + "</tr>")
    for number in range(23, 32):
        parts.append(f"<tr><td>{number}. Time question {number}</td>" + "".join(f"<td>{i + 1}</td>" for i in range(6)) + "</tr>")
    parts.append("</table><p>32. Single listed</p>" + "".join(f"<p>{value} - Last {value}</p>" for value in range(1, 6)))
    parts.append("<p>How TRUE or FALSE is each statement.</p><table><tr><td></td>" + "".join(f"<td>Truth {i}</td>" for i in range(5)) + "</tr>")
    for number in range(33, 37):
        parts.append(f"<tr><td>{number}. Truth question {number}</td>" + "".join(f"<td>{i + 1}</td>" for i in range(5)) + "</tr>")
    parts.append("</table><footer><p>Footer text</p></footer></main>")
    return "".join(parts)


def main() -> None:
    questions = parse_rand(page())
    assert sorted(questions) == list(range(1, 37))
    assert questions[1]["labels"] == [f"Choice {value}" for value in range(1, 6)] and questions[1]["matrix"] is None
    assert questions[3]["matrix"] == ["Head A", "Head B, more", "Head C"]
    assert questions[12]["matrix"] == ["Head A", "Head B, more", "Head C"]
    assert questions[13]["matrix"] == ["Yes", "No"] and questions[19]["matrix"] == ["Yes", "No"]
    assert questions[20]["matrix"] is None and len(questions[20]["labels"]) == 5
    assert len(questions[21]["labels"]) == 6
    assert questions[23]["matrix"] == [f"Time {i}" for i in range(6)]
    assert questions[32]["matrix"] is None and len(questions[32]["labels"]) == 5
    assert questions[36]["matrix"] == [f"Truth {i}" for i in range(5)]
    assert questions[36]["text"] == "Truth question 36"
    print("通过")


if __name__ == "__main__":
    main()
