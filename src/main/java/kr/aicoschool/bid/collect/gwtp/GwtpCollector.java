package kr.aicoschool.bid.collect.gwtp;

import kr.aicoschool.bid.collect.*;
import kr.aicoschool.bid.collect.detail.DeadlineText;
import kr.aicoschool.bid.collect.detail.DetailDeadlines;
import kr.aicoschool.bid.collect.detail.DetailText;
import kr.aicoschool.bid.collect.detail.Ocr;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 강원테크노파크 게시판 (HTML, API·RSS 없음): 모집공고(sub01b)·계약공고(sub01c).
 * - 수집 예절: 목록 첫 쪽만, 쪽 사이 1초 쉼, User-Agent aicoschool-bid-collector/1.0.
 *   robots.txt(2026-12-14)는 /admin_new_sec/, /admsec/, /data/ 만 막는다 → /gwtp/bbsNew_list.php 는 허용.
 * - 선택자는 실제 목록 쪽(2026-12-14)을 보고 정했다(테스트 사본: src/test/resources/gwtp). 표 머리(번호·구분·제목·작성자·등록일)의
 *   글자로 칸을 찾으므로 칸 순서가 바뀌어도 된다. 표를 못 찾으면 화면이 바뀐 것 → 오류로 남긴다.
 * - 상단 고정 "공지" 행도 공고라 같이 받는다. 같은 글이 공지와 일반 행에 두 번 나오면 키가 같아 한 건이 된다.
 * - 공고 키: "게시판코드-idx". 링크의 bbs_data 는 base64 로 된 "idx=3784&startPage=…&code=sub01b…" 이고,
 *   idx 외의 값(쪽 번호 등)은 행마다 달라서 idx 만 쓴다.
 * - 제목은 목록에서 길면 ".." 로 잘린다. 마감일은 목록에 없다.
 *   → 상세 쪽(bbsNew_view.php, robots 허용)에서 마감일과 전체 제목을 읽는다(DetailDeadlines: 새 공고·마감일 없는 공고만).
 *   상세 쪽 구조(2026-12-14): table.table-striped 첫 행 th 가 "제 목 : …", 본문은 td.img_td. 본문이 그림·첨부뿐인 글도 많다.
 * - 본문 글에서 마감일을 못 찾으면 본문 그림을 OCR 로 읽는다(그림 3장까지, 장당 5MB까지). 찾으면 "마감 확인 필요" 표시.
 *   그림은 쪽 안에 박힌 것(data:image)과 같은 사이트 그림만. 단 robots.txt 가 /data/ 를 막는데 올린 그림은 거의
 *   /data/upload/editor/… 에 있어서 받지 않는다 → 실제로는 쪽 안에 박힌 그림만 읽는다.
 */
@Component
public class GwtpCollector implements SourceCollector {

    static final String ORIGIN = "https://www.gwtp.or.kr";
    static final String LIST = ORIGIN + "/gwtp/bbsNew_list.php?code=%s&keyvalue=sub01";
    static final Map<String, String> BOARDS = Map.of("sub01b", "모집공고", "sub01c", "계약공고");
    static final List<String> ORDER = List.of("sub01b", "sub01c");
    static final String USER_AGENT = "aicoschool-bid-collector/1.0";
    private static final long PAUSE_MS = 1000;
    private static final Pattern IDX = Pattern.compile("(?:^|&)idx=(\\d+)");

    private static final Pattern TITLE_HEAD = Pattern.compile("^제\\s*목\\s*:\\s*");
    static final int MAX_IMAGES = 3;
    static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    /** robots.txt(2026-12-14)가 막은 길. 그림 주소가 여기로 시작하면 받지 않는다 */
    static final List<String> ROBOTS_DISALLOW = List.of("/admin_new_sec/", "/admsec/", "/data/");

    private final RestClient http;
    private final BidProperties props;
    private final DetailDeadlines details;
    private final Ocr ocr;

    public GwtpCollector(RestClient publicApiClient, BidProperties props, DetailDeadlines details, Ocr ocr) {
        this.http = publicApiClient;
        this.props = props;
        this.details = details;
        this.ocr = ocr;
    }

    @Override
    public Source source() {
        return Source.GWTP;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public boolean usesWindow() {
        return false;
    }

    @Override
    public List<NoticeDraft> fetch(CollectWindow ignored) {
        List<NoticeDraft> out = new ArrayList<>();
        for (int i = 0; i < ORDER.size(); i++) {
            if (i > 0) {
                pause();
            }
            String code = ORDER.get(i);
            String url = LIST.formatted(code);
            byte[] body = Retry.call("강원테크노파크 " + BOARDS.get(code),
                    () -> http.get().uri(url).header("User-Agent", USER_AGENT).retrieve().body(byte[].class));
            out.addAll(parse(body, code, url));
        }
        return details.fill(out, this::readDetail);
    }

    private DetailDeadlines.Detail readDetail(NoticeDraft d) {
        pause();
        byte[] body = http.get().uri(d.detailUrl()).header("User-Agent", USER_AGENT).retrieve().body(byte[].class);
        LocalDate posted = d.postedAt() == null ? LocalDate.now(props.zone()) : d.postedAt().atZone(props.zone()).toLocalDate();
        return detail(body, d.detailUrl(), posted);
    }

    /** 상세 쪽 → 제목·마감일. 본문 글에 없으면 본문 그림을 OCR(찾으면 ocr=true). */
    DetailDeadlines.Detail detail(byte[] body, String url, LocalDate posted) {
        DetailDeadlines.Detail found = parseDetail(body, url, posted);
        if (found.deadline() != null || !ocr.available()) {
            return found;
        }
        for (String src : imageSources(body, url)) {
            Instant deadline = DeadlineText.extract(ocr.read(image(src)), posted, props.zone());
            if (deadline != null) {
                return new DetailDeadlines.Detail(found.title(), deadline, true);
            }
        }
        return found;
    }

    /** 본문(td.img_td) 그림 주소, 앞에서 MAX_IMAGES 개. 쪽 안에 박힌 그림(data:image)과 robots 가 허용한 같은 사이트 그림만. */
    static List<String> imageSources(byte[] body, String url) {
        Element content = detailDoc(body, url).selectFirst("table.table-striped td.img_td");
        List<String> out = new ArrayList<>();
        if (content == null) {
            return out;
        }
        for (Element img : content.select("img[src]")) {
            String src = img.attr("src").strip();
            String abs = src.startsWith("data:") ? src : img.absUrl("src");
            if (out.size() >= MAX_IMAGES) {
                break;
            }
            if (out.contains(abs)) {
                continue;
            }
            if (abs.startsWith("data:image/") && abs.contains(";base64,")) {
                out.add(abs);
            } else if (abs.startsWith(ORIGIN + "/") && ROBOTS_DISALLOW.stream().noneMatch(p -> abs.startsWith(ORIGIN + p))) {
                out.add(abs);
            }
        }
        return out;
    }

    /** 그림 바이트. 박힌 그림은 풀고, 주소면 1초 쉬고 받는다. 5MB 넘으면 null. */
    private byte[] image(String src) {
        byte[] bytes;
        if (src.startsWith("data:")) {
            String b64 = src.substring(src.indexOf(";base64,") + 8);
            if (b64.length() > MAX_IMAGE_BYTES / 3 * 4 + 4) {
                return null;
            }
            try {
                bytes = Base64.getMimeDecoder().decode(b64);
            } catch (IllegalArgumentException e) {
                return null;
            }
        } else {
            pause();
            bytes = http.get().uri(src).header("User-Agent", USER_AGENT).retrieve().body(byte[].class);
        }
        return bytes == null || bytes.length > MAX_IMAGE_BYTES ? null : bytes;
    }

    /** 상세 쪽 → 전체 제목 + 마감일. 본문에서 못 찾으면 제목의 "(~27년 1월 6일 마감)" 도 본다. */
    DetailDeadlines.Detail parseDetail(byte[] body, String url, LocalDate posted) {
        Element table = detailDoc(body, url).selectFirst("table.table-striped");
        if (table == null) {
            return new DetailDeadlines.Detail(null, null);
        }
        return parseDetailTable(table, posted);
    }

    /** 바이트로 받아 쪽에 적힌 문자셋을 따른다. */
    private static Document detailDoc(byte[] body, String url) {
        try {
            return Jsoup.parse(new ByteArrayInputStream(body == null ? new byte[0] : body), null, url);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private DetailDeadlines.Detail parseDetailTable(Element table, LocalDate posted) {
        String title = null;
        Element head = table.selectFirst("tr th");
        if (head != null) {
            Element copy = head.clone();
            copy.select("button").remove();
            title = blankToNull(cleanTitle(TITLE_HEAD.matcher(copy.text().strip()).replaceFirst("")));
        }
        String text = DetailText.of(table.selectFirst("td.img_td")) + (title == null ? "" : title);
        return new DetailDeadlines.Detail(title, DeadlineText.extract(text, posted, props.zone()));
    }

    private static void pause() {
        try {
            Thread.sleep(PAUSE_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("강원테크노파크 수집 중단", e);
        }
    }

    List<NoticeDraft> parse(byte[] body, String code, String pageUrl) {
        Document doc;
        try {
            doc = Jsoup.parse(new ByteArrayInputStream(body == null ? new byte[0] : body), null, pageUrl);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Element table = doc.selectFirst("table.table-hover");
        if (table == null) {
            throw new ApiException("강원테크노파크 " + BOARDS.get(code) + ": 목록 표가 없음(화면이 바뀌었을 수 있음)", true);
        }
        List<String> heads = table.select("thead th").eachText();
        int titleCol = heads.indexOf("제목");
        int writerCol = heads.indexOf("작성자");
        int dateCol = heads.indexOf("등록일");
        int kindCol = heads.indexOf("구분");
        if (titleCol < 0 || dateCol < 0) {
            throw new ApiException("강원테크노파크 " + BOARDS.get(code) + ": 표 머리가 다름 " + heads, false);
        }
        List<NoticeDraft> out = new ArrayList<>();
        for (Element row : table.select("tbody > tr")) {
            Elements cells = row.select("> td");
            if (cells.size() < heads.size()) {
                continue;
            }
            Element a = cells.get(titleCol).selectFirst("a[href*=bbsNew_view.php]");
            String idx = a == null ? null : idx(a.attr("href"));
            if (idx == null) {
                continue;
            }
            // 공지 행은 상태 버튼(모집중/완료)이 a 안에 있고 제목은 span.ellipsis 에 있다
            Element span = a.selectFirst("span.ellipsis");
            String title = cleanTitle(span != null ? span.text() : a.text());
            String kind = BOARDS.get(code);
            if (kindCol >= 0 && !cells.get(kindCol).text().isBlank()) {
                kind = kind + " · " + cells.get(kindCol).text().strip();
            }
            out.add(new NoticeDraft(
                    Source.GWTP,
                    code + "-" + idx,
                    title,
                    "강원테크노파크",
                    writerCol < 0 ? null : blankToNull(cells.get(writerCol).text()),
                    kind,
                    "강원",
                    Parse.instant(cells.get(dateCol).text(), props.zone()),
                    null,
                    a.absUrl("href"),
                    null,
                    row.outerHtml(),
                    List.of(Tags.GANGWON)));
        }
        return out;
    }

    /** href 의 bbs_data(base64) 를 풀어 idx 값을 꺼낸다. 뒤에 붙는 "||" 는 떼고 푼다. */
    static String idx(String href) {
        int at = href.indexOf("bbs_data=");
        if (at < 0) {
            return null;
        }
        String data = href.substring(at + 9);
        int end = data.indexOf('|');
        if (end >= 0) {
            data = data.substring(0, end);
        }
        int amp = data.indexOf('&');
        if (amp >= 0) {
            data = data.substring(0, amp);
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(data), StandardCharsets.UTF_8);
            Matcher m = IDX.matcher(decoded);
            return m.find() ? m.group(1) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static final java.util.regex.Pattern NO_PREFIX = java.util.regex.Pattern.compile("^\\(\\d{4}-\\d+호\\)\\s*");

    /** "(2026-240호) 2026년 …" → "2026년 …". 공고 번호는 원본(raw)에 남아 있다. */
    static String cleanTitle(String s) {
        return NO_PREFIX.matcher(s.strip()).replaceFirst("");
    }
}
