package kr.aicoschool.bid.collect.gwedu;

import kr.aicoschool.bid.collect.ApiException;
import kr.aicoschool.bid.collect.detail.DetailText;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 강원 교육청 게시판 쪽 읽기(네트워크 없음). 선택자는 2026-12-14 실제 쪽을 보고 정했다(테스트 사본: src/test/resources/gwedu).
 * - 지원청 목록: table.wb (모바일용 table.mb 는 무시). HTML 이 깨져 &lt;tr&gt; 가 두 번 열리므로 제목 칸(td.link)에서 시작해 같은 행의 칸을 읽는다.
 *   링크는 onclick="goView('게시판ID','글번호', …)". 작성일 칸은 YYYY-MM-DD.
 * - 지원청 RSS: item 의 title·link 만 있다(pubDate 없음, description 은 "}"). 글번호는 link 의 boardSeq.
 * - 도교육청 목록: table.board_table tbody tr, 고정 공지(tr.notice_wrap)는 건너뜀. 링크는 goView('글번호', …), 제목은 a 의 title.
 * - 상세: 지원청 div.viewBox(본문)·h1.tit(제목)·ul.infoBox(작성일), 도교육청 div.board_detail 의 div.bo_con·em.title·dl(작성일).
 * 작성자 칸은 읽지 않는다(도교육청은 실명이 나옴).
 */
final class GweduPages {

    /** 목록이나 RSS 의 글 하나. posted 는 RSS 에서 온 것이면 null */
    record Post(String seq, String title, LocalDate posted) {
    }

    /** 상세 쪽에서 읽은 것. 없으면 null */
    record Detail(String title, LocalDate posted, String text) {
    }

    private static final Pattern GO_VIEW_BOARD = Pattern.compile("goView\\(\\s*'\\d+'\\s*,\\s*'(\\d+)'");
    private static final Pattern GO_VIEW_GWE = Pattern.compile("goView\\(\\s*'(\\d+)'");
    private static final Pattern BOARD_SEQ = Pattern.compile("[?&]boardSeq=(\\d+)");
    private static final Pattern DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");
    /** 나라장터 공고번호(차수 "-000" 은 뺌). 예: R26BK01898979 */
    static final Pattern G2B_NO = Pattern.compile("(?<![A-Za-z0-9])R\\d{2}[A-Z]{2}\\d{8}(?!\\d)");

    private GweduPages() {
    }

    /** 교육지원청 목록 첫 쪽 */
    static List<Post> boardList(byte[] body, String url) {
        Document doc = html(body, url);
        Element table = doc.selectFirst("table.wb");
        if (table == null) {
            throw new ApiException("교육지원청 목록 표가 없음(화면이 바뀌었을 수 있음): " + url, false);
        }
        List<Post> out = new ArrayList<>();
        for (Element a : table.select("td.link a[onclick*=goView]")) {
            Matcher m = GO_VIEW_BOARD.matcher(a.attr("onclick"));
            if (!m.find()) {
                continue;
            }
            out.add(new Post(m.group(1), clean(a.text()), rowDate(a)));
        }
        return out;
    }

    /** 교육지원청 RSS */
    static List<Post> rss(byte[] body) {
        Document doc = Jsoup.parse(new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8), "", Parser.xmlParser());
        List<Post> out = new ArrayList<>();
        for (Element item : doc.select("item")) {
            Element title = item.selectFirst("title");
            Element link = item.selectFirst("link");
            if (title == null || link == null) {
                continue;
            }
            Matcher m = BOARD_SEQ.matcher(Parser.unescapeEntities(link.text(), false));
            // RSS 제목은 CDATA 안에 "&amp;nbsp;" 처럼 두 번 이스케이프된 채 온다(12-14 영월). 두 번 풀어 목록 제목과 맞춘다
            String text = Parser.unescapeEntities(Parser.unescapeEntities(title.text(), false), false);
            if (m.find() && !text.isBlank()) {
                out.add(new Post(m.group(1), clean(text), null));
            }
        }
        return out;
    }

    /** 도교육청 계약공개 공고보기 목록 첫 쪽(고정 공지 뺌) */
    static List<Post> gweList(byte[] body, String url) {
        Document doc = html(body, url);
        Element table = doc.selectFirst("table.board_table");
        if (table == null) {
            throw new ApiException("도교육청 계약공개 목록 표가 없음(화면이 바뀌었을 수 있음)", false);
        }
        List<Post> out = new ArrayList<>();
        for (Element row : table.select("tbody > tr")) {
            if (row.hasClass("notice_wrap")) {
                continue;
            }
            Element a = row.selectFirst("a[onclick*=goView]");
            Matcher m = a == null ? null : GO_VIEW_GWE.matcher(a.attr("onclick"));
            if (m == null || !m.find()) {
                continue;
            }
            Element copy = a.clone();
            copy.select("span.new").remove();
            String title = a.hasAttr("title") && !a.attr("title").isBlank() ? a.attr("title") : copy.text();
            out.add(new Post(m.group(1), clean(title), rowDate(a)));
        }
        return out;
    }

    /** 상세 쪽(지원청·도교육청 둘 다) */
    static Detail detail(byte[] body, String url) {
        Document doc = html(body, url);
        Element content = doc.selectFirst("div.viewBox");
        if (content == null) {
            content = doc.selectFirst("div.board_detail div.bo_con");
        }
        String title = null;
        Element h1 = doc.selectFirst("h1.tit");
        if (h1 != null) {
            Element copy = h1.clone();
            copy.select("strong").remove();
            title = clean(copy.text());
        } else if (doc.selectFirst("div.board_detail em.title") != null) {
            title = clean(doc.selectFirst("div.board_detail em.title").text());
        }
        LocalDate posted = null;
        Element info = doc.selectFirst("ul.infoBox, div.board_detail div.bo_head");
        if (info != null) {
            for (Element e : info.select("li, dd")) {
                String label = e.tagName().equals("li") ? e.text() : e.previousElementSibling() == null ? "" : e.previousElementSibling().text();
                if (label.contains("작성일")) {
                    posted = date(e.text());
                    break;
                }
            }
        }
        return new Detail(title == null || title.isEmpty() ? null : title, posted, DetailText.of(content));
    }

    /** 본문에서 처음 나오는 나라장터 공고번호. 없으면 null */
    static String g2bNo(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = G2B_NO.matcher(text);
        return m.find() ? m.group() : null;
    }

    /** 제목 칸(a)이 든 행에서 YYYY-MM-DD 칸 */
    private static LocalDate rowDate(Element a) {
        Element row = a.closest("tr");
        if (row == null) {
            return null;
        }
        for (Element td : row.select("> td")) {
            LocalDate d = date(td.text().strip());
            if (d != null && td.text().strip().length() == 10) {
                return d;
            }
        }
        return null;
    }

    private static LocalDate date(String s) {
        Matcher m = DATE.matcher(s == null ? "" : s);
        if (!m.find()) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    private static Document html(byte[] body, String url) {
        try {
            return Jsoup.parse(new ByteArrayInputStream(body == null ? new byte[0] : body), null, url);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
