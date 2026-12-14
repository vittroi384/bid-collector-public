package kr.aicoschool.bid.collect.gwd;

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
import org.jsoup.parser.Parser;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 강원특별자치도청 공고/고시 RSS (docs/sources-extra.md C). 키 없음, 늘 켜 둔다.
 * - RSS 1.0(RDF): item 마다 title, link(상대 경로 /portal/bulletin/notification?articleSeq=…), dc:date(YYYY-MM-DD), dc:creator(담당 부서).
 * - 한 번에 최근 20건. 6시간마다 한 번 부르므로 쉼은 필요 없다. User-Agent 는 수집 예절대로.
 * - 관련 없는 고시(도로구역 등)가 많지만 거르기는 키워드 분류(Classifier)에 맡긴다.
 * - 공고 키: link 의 articleSeq 값, 없으면 link 전체.
 * - 마감일은 RSS 에 없다 → link 상세 쪽(robots 허용)의 본문(div.skinTb-conts)에서 읽는다(DetailDeadlines: 새 공고·마감일 없는 공고만).
 *   본문은 공고 요약뿐인 글이 대부분(2026-12-14 실제 14건 중 0건)이라, 본문에서 못 찾으면 첫 .hwpx 첨부(공고문)를
 *   한 번 더 받아(1초 쉼, /egf/… robots 허용) 안의 글에서 찾는다(Hwpx). .hwp 는 읽지 않는다.
 *   그래도 없으면 첫 .pdf 첨부: 글 층이 있으면 그 글(Pdf.text), 없으면(스캔본) 앞 3쪽을 그림으로 그려 OCR.
 *   OCR 로 찾은 마감일만 "마감 확인 필요" 표시. 그래도 없으면 마감일 없이 둔다.
 */
@Component
public class GwdCollector implements SourceCollector {

    static final String FEED = "https://state.gwd.go.kr/portal/bulletin/notification?mode=rss&articleSeq=0";
    static final String ORIGIN = "https://state.gwd.go.kr";
    static final String USER_AGENT = "aicoschool-bid-collector/1.0";
    private static final Pattern SEQ = Pattern.compile("[?&]articleSeq=(\\d+)");

    private final RestClient http;
    private final BidProperties props;
    private final DetailDeadlines details;
    private final Ocr ocr;

    public GwdCollector(RestClient publicApiClient, BidProperties props, DetailDeadlines details, Ocr ocr) {
        this.http = publicApiClient;
        this.props = props;
        this.details = details;
        this.ocr = ocr;
    }

    @Override
    public Source source() {
        return Source.GWD;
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
        byte[] body = Retry.call("강원도청 RSS",
                () -> http.get().uri(FEED).header("User-Agent", USER_AGENT).retrieve().body(byte[].class));
        return details.fill(parse(body), this::readDetail);
    }

    private DetailDeadlines.Detail readDetail(NoticeDraft d) {
        LocalDate posted = d.postedAt() == null ? LocalDate.now(props.zone()) : d.postedAt().atZone(props.zone()).toLocalDate();
        DetailDeadlines.pause();
        Document page = page(get(d.detailUrl()), d.detailUrl());
        Instant deadline = bodyDeadline(page, posted);
        String hwpx = hwpxUrl(page);
        if (deadline == null && hwpx != null) {
            DetailDeadlines.pause();
            deadline = DeadlineText.extract(Hwpx.text(get(hwpx)), posted, props.zone());
        }
        String pdf = attachUrl(page, "pdf");
        if (deadline == null && pdf != null) {
            DetailDeadlines.pause();
            return pdfDeadline(get(pdf), posted);
        }
        return new DetailDeadlines.Detail(null, deadline);
    }

    /** PDF → 마감일. 글 층이 있으면 그 글로(표시 없음), 없으면 앞 쪽 그림을 OCR(찾으면 ocr=true). */
    DetailDeadlines.Detail pdfDeadline(byte[] file, LocalDate posted) {
        String text = Pdf.text(file);
        if (text != null) {
            return new DetailDeadlines.Detail(null, DeadlineText.extract(text, posted, props.zone()));
        }
        if (!ocr.available()) {
            return new DetailDeadlines.Detail(null, null);
        }
        for (byte[] png : Pdf.pageImages(file)) {
            Instant deadline = DeadlineText.extract(ocr.read(png), posted, props.zone());
            if (deadline != null) {
                return new DetailDeadlines.Detail(null, deadline, true);
            }
        }
        return new DetailDeadlines.Detail(null, null);
    }

    private byte[] get(String url) {
        return http.get().uri(url).header("User-Agent", USER_AGENT).retrieve().body(byte[].class);
    }

    /** 상세 쪽 본문 → 마감일(못 찾으면 null). */
    Instant parseDetail(byte[] body, String url, LocalDate posted) {
        return bodyDeadline(page(body, url), posted);
    }

    private Instant bodyDeadline(Document page, LocalDate posted) {
        return DeadlineText.extract(DetailText.of(page.selectFirst("div.skinTb-conts")), posted, props.zone());
    }

    static Document page(byte[] body, String url) {
        try {
            return Jsoup.parse(new ByteArrayInputStream(body == null ? new byte[0] : body), null, url);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 첨부 중 첫 .hwpx 내려받기 주소. 없으면 null. 첨부 링크 안의 아이콘 칸(icoFile-data-hwpx)으로 형식을 안다. */
    static String hwpxUrl(Document page) {
        return attachUrl(page, "hwpx");
    }

    static String attachUrl(Document page, String ext) {
        Element a = page.selectFirst("div.attachFile a:has(span.icoFile-data-" + ext + ")");
        return a == null ? null : a.absUrl("href");
    }

    /** 바이트로 받아 XML 선언의 문자셋을 따른다(없으면 UTF-8). */
    List<NoticeDraft> parse(byte[] body) {
        Document doc;
        try {
            doc = Jsoup.parse(new ByteArrayInputStream(body == null ? new byte[0] : body), null, ORIGIN, Parser.xmlParser());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (doc.getElementsByTag("channel").isEmpty()) {
            // 점검 화면 같은 HTML 이 오면 다음에 다시
            throw new ApiException("강원도청 RSS 아님: " + abbreviate(doc.text()), true);
        }
        List<NoticeDraft> out = new ArrayList<>();
        for (Element item : doc.getElementsByTag("item")) {
            String link = Parse.url(text(item, "link"), ORIGIN);
            if (link == null) {
                continue;
            }
            Matcher m = SEQ.matcher(link);
            out.add(new NoticeDraft(
                    Source.GWD,
                    m.find() ? m.group(1) : link,
                    text(item, "title"),
                    "강원특별자치도",
                    text(item, "dc:creator"),
                    "공고/고시",
                    "강원",
                    Parse.instant(text(item, "dc:date"), props.zone()),
                    null,
                    link,
                    null,
                    item.outerHtml(),
                    List.of(Tags.GANGWON)));
        }
        return out;
    }

    private static String text(Element item, String tag) {
        Element e = item.getElementsByTag(tag).first();
        if (e == null) {
            return null;
        }
        String s = e.text().strip();
        return s.isEmpty() ? null : s;
    }

    private static String abbreviate(String s) {
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
