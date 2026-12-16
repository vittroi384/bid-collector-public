"""한글 문서 도구(python-hwpx). 서버(HwpTool.java)가 명령으로 부른다. 결과는 표준 출력에 JSON 한 줄.

  read <입력>                  글·표(합친 칸은 첫 칸만) → {"text", "tables":[{"index","title","rows","cols","cells":[{"row","col","rowSpan","colSpan","text"}]}]}
  fill <입력> <출력> <값.json> 값.json = [{"table","row","col","value"}] → 표 칸에 값만 넣고 나머지는 원본 그대로(patch) 저장 → {"filled","skipped":[...]}
  new  <출력> <초안.json>       초안.json = {"title","sections":[{"heading","paragraphs":[...]}]} → 새 hwpx → {"ok":true}

.hwp(5.0)도 읽는다. 저장은 늘 .hwpx. 실패하면 {"error": "..."} 와 종료 코드 1.
"""
import json
import sys

from hwpx import HwpxDocument

MAX_TEXT = 200_000


def out(obj, code=0):
    sys.stdout.write(json.dumps(obj, ensure_ascii=False))
    sys.stdout.flush()
    sys.exit(code)


def read(path):
    doc = HwpxDocument.open(path)
    text = doc.text.plain()
    tables = []
    for t in doc.tables.map()["tables"]:
        cells = [
            {"row": c["row"], "col": c["col"], "rowSpan": c.get("row_span", 1), "colSpan": c.get("col_span", 1),
             "text": (c.get("text") or "").strip()}
            for c in t["cells"] if c.get("is_anchor", True)
        ]
        title = (t.get("header_text") or t.get("preceding_paragraph_text") or "").strip()
        tables.append({"index": t["table_index"], "title": title[:80], "rows": t.get("rows"), "cols": t.get("cols"),
                       "cells": cells})
    return {"text": text[:MAX_TEXT], "truncated": len(text) > MAX_TEXT, "tables": tables}


def fill(src, dst, values_path):
    with open(values_path, encoding="utf-8") as f:
        values = json.load(f)
    doc = HwpxDocument.open(src)
    filled, skipped = 0, []
    for v in values:
        try:
            cell = doc.tables.with_nested[int(v["table"])].cell(int(v["row"]), int(v["col"]))
            cell.text = str(v["value"])
            filled += 1
        except Exception as e:  # 칸 번호가 틀린 값은 건너뛰고 나머지는 채운다
            skipped.append({"table": v.get("table"), "row": v.get("row"), "col": v.get("col"), "error": str(e)[:200]})
    doc.save(dst, mode="patch", fallback="error")
    return {"filled": filled, "skipped": skipped}


def new(dst, draft_path):
    with open(draft_path, encoding="utf-8") as f:
        draft = json.load(f)
    doc = HwpxDocument.new()
    doc.add_heading(draft.get("title") or "제안서 초안", level=1)
    for s in draft.get("sections") or []:
        if s.get("heading"):
            doc.add_heading(s["heading"], level=2)
        for p in s.get("paragraphs") or []:
            doc.add_paragraph(str(p))
    doc.save(dst)
    return {"ok": True}


def main(argv):
    if len(argv) >= 2 and argv[0] == "read":
        return read(argv[1])
    if len(argv) >= 4 and argv[0] == "fill":
        return fill(argv[1], argv[2], argv[3])
    if len(argv) >= 3 and argv[0] == "new":
        return new(argv[1], argv[2])
    raise ValueError("사용: read <입력> | fill <입력> <출력> <값.json> | new <출력> <초안.json>")


if __name__ == "__main__":
    try:
        out(main(sys.argv[1:]))
    except Exception as e:
        out({"error": f"{type(e).__name__}: {e}"[:500]}, 1)
