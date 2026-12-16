package kr.aicoschool.bid.ai;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import kr.aicoschool.bid.collect.gwd.Hwpx;
import kr.aicoschool.bid.collect.gwd.Pdf;
import kr.aicoschool.bid.link.Attachments;
import kr.aicoschool.bid.link.Attachments.Attachment;

/**
 * 공고 첨부 내려받기·글 꺼내기.
 * 내려받기는 공공기관 주소(.go.kr·.or.kr·.re.kr)만: 원본에 적힌 주소를 서버가 대신 여는 것이라 안쪽 주소를 열지 않게.
 */
@Component
public class DocReader {

    static final int MAX_FILE = 15 * 1024 * 1024;

    private final RestClient http;
    private final HwpTool hwp;

    public DocReader(RestClient publicApiClient, HwpTool hwp) {
        this.http = publicApiClient;
        this.hwp = hwp;
    }

    public HwpTool hwp() {
        return hwp;
    }

    /** 공고문다운 이름(제안요청·공고문·과업·규격)을 앞으로. hwpx·hwp·PDF 만. */
    public static List<Attachment> noticeDocs(List<Attachment> all) {
        return all.stream()
                .filter(a -> List.of("hwpx", "hwp", "pdf").contains(ext(a)))
                .sorted(Comparator.comparingInt(DocReader::rank))
                .limit(3).toList();
    }

    /** 서식이 들어 있을 수 있는 한글 문서(hwp·hwpx). 서식·양식 이름을 앞으로, 5개까지. */
    public static List<Attachment> formDocs(List<Attachment> all) {
        return all.stream()
                .filter(a -> List.of("hwpx", "hwp").contains(ext(a)))
                .sorted(Comparator.comparingInt(a -> {
                    String n = a.name() == null ? "" : a.name();
                    return n.contains("서식") || n.contains("양식") ? 0 : n.contains("제안요청") ? 1 : 2;
                }))
                .limit(5).toList();
    }

    private static int rank(Attachment a) {
        String n = a.name() == null ? "" : a.name();
        int kind = 5;
        String[] keys = {"제안요청", "공고문", "과업", "규격", "공고"};
        for (int i = 0; i < keys.length; i++) {
            if (n.contains(keys[i])) {
                kind = i;
                break;
            }
        }
        if (n.contains("서식") || n.contains("양식")) {
            kind = 6;
        }
        String e = ext(a);
        return kind * 3 + (e.equals("hwpx") ? 0 : e.equals("hwp") ? 1 : 2);
    }

    public static String ext(Attachment a) {
        String e = a.ext() != null ? a.ext() : "";
        if (e.isEmpty() && a.name() != null && a.name().contains(".")) {
            e = a.name().substring(a.name().lastIndexOf('.') + 1);
        }
        return e.toLowerCase(Locale.ROOT);
    }

    static boolean allowedHost(String url) {
        try {
            URI u = URI.create(url);
            String h = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            return ("https".equals(u.getScheme()) || "http".equals(u.getScheme()))
                    && (h.endsWith(".go.kr") || h.endsWith(".or.kr") || h.endsWith(".re.kr"));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 내려받기. 막힌 주소·실패·너무 큰 파일은 null. */
    public byte[] download(Attachment a) {
        if (a.url() == null || !allowedHost(a.url())) {
            return null;
        }
        try {
            byte[] body = http.get().uri(URI.create(a.url())).retrieve().body(byte[].class);
            return body == null || body.length == 0 || body.length > MAX_FILE ? null : body;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 첨부 하나의 글. 못 읽으면 null. */
    public String text(Attachment a, byte[] body) {
        if (body == null) {
            return null;
        }
        return switch (ext(a)) {
            case "hwpx" -> {
                String t = Hwpx.text(body);
                if (t == null || t.isBlank()) {
                    HwpTool.Doc d = hwp.read(body, "hwpx");
                    t = d == null ? null : d.text();
                }
                yield t;
            }
            case "hwp" -> {
                HwpTool.Doc d = hwp.read(body, "hwp");
                yield d == null ? null : d.text();
            }
            case "pdf" -> Pdf.text(body);
            default -> null;
        };
    }

    /** 공고문 글: 공고문다운 첨부를 차례로 받아 처음 읽히는 것. 없으면 null. */
    public Read firstNoticeText(List<Attachment> all, int maxChars) {
        for (Attachment a : noticeDocs(all)) {
            String t = text(a, download(a));
            if (t != null && !t.isBlank()) {
                boolean cut = t.length() > maxChars;
                return new Read(a.name(), cut ? t.substring(0, maxChars) : t, cut);
            }
        }
        return null;
    }

    public record Read(String name, String text, boolean truncated) {
    }

    public static List<Attachment> attachments(kr.aicoschool.bid.notice.Source source, String raw) {
        return Attachments.of(source, raw);
    }
}
