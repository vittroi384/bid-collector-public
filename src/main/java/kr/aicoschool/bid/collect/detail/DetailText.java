package kr.aicoschool.bid.collect.detail;

import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;

/** 상세 쪽 본문(HTML)을 줄 단위 글로. 문단·줄바꿈·표 행이 한 줄, 표 칸은 공백으로 잇는다. */
public final class DetailText {

    private DetailText() {
    }

    public static String of(Element body) {
        if (body == null) {
            return "";
        }
        Element copy = body.clone();
        copy.select("script, style").remove();
        // 원본 HTML 의 줄바꿈·들여쓰기는 공백 하나로(문장 중간에서 줄이 끊기지 않게)
        for (Element e : copy.getAllElements()) {
            for (TextNode t : e.textNodes()) {
                t.text(t.getWholeText().replaceAll("\\s+", " "));
            }
        }
        for (Element e : copy.select("br")) {
            e.after(new TextNode("\n"));
        }
        for (Element e : copy.select("p, div, tr, li, h1, h2, h3, h4, h5, h6, dt, dd")) {
            e.appendChild(new TextNode("\n"));
        }
        for (Element e : copy.select("td, th")) {
            e.appendChild(new TextNode(" "));
        }
        StringBuilder out = new StringBuilder();
        for (String line : copy.wholeText().split("\n")) {
            String s = line.replaceAll("[ \\u00a0]+", " ").strip();
            if (!s.isEmpty()) {
                out.append(s).append('\n');
            }
        }
        return out.toString();
    }
}
