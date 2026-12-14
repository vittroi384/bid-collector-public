package kr.aicoschool.bid.link;

import kr.aicoschool.bid.notice.Source;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 받은 원본(raw)에서 첨부파일(공고문·제안요청서·규격서) 목록을 뽑는다. 저장하지 않고 상세를 열 때마다 계산.
 * - 나라장터: ntceSpecDocUrl1..10 + ntceSpecFileNm1..10, 표준 공고서 stdNtceDocUrl(앞 목록과 주소가 같으면 뺌)
 * - 사전규격: specDocFileUrl1..5 (파일 이름 필드가 없어 "규격서 1" 처럼 부른다)
 * - 기업마당: flpthNm·fileNm('@' 로 여러 개, 순서대로 짝), printFlpthNm·printFileNm(본문 출력 파일)
 *   주소에 downloadToken 이 붙어 있어 시간이 지나면 막힐 수 있다 [미확인]
 * - 과기정통부: files[].file.fileName·fileUrl
 * - 나머지 출처는 목록에 첨부 정보가 없다.
 * 화면이 href 로 쓰므로 http(s) 주소만 남긴다.
 */
public final class Attachments {

    public record Attachment(String name, String url, String ext) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Attachments() {
    }

    public static List<Attachment> of(Source source, String raw) {
        JsonNode n;
        try {
            n = raw == null || !raw.strip().startsWith("{") ? null : JSON.readTree(raw);
        } catch (RuntimeException e) {
            return List.of();
        }
        if (n == null) {
            return List.of();
        }
        Map<String, Attachment> out = new LinkedHashMap<>();   // 주소가 같으면 하나만
        switch (source) {
            case G2B -> {
                for (int i = 1; i <= 10; i++) {
                    add(out, text(n, "ntceSpecFileNm" + i), text(n, "ntceSpecDocUrl" + i), "공고 첨부 " + i);
                }
                add(out, null, text(n, "stdNtceDocUrl"), "표준 공고서");
            }
            case G2B_PRESPEC -> {
                for (int i = 1; i <= 5; i++) {
                    add(out, null, text(n, "specDocFileUrl" + i), "규격서 " + i);
                }
            }
            case BIZINFO -> {
                String[] urls = split(text(n, "flpthNm"));
                String[] names = split(text(n, "fileNm"));
                for (int i = 0; i < urls.length; i++) {
                    add(out, i < names.length ? names[i] : null, urls[i], "첨부 " + (i + 1));
                }
                add(out, text(n, "printFileNm"), text(n, "printFlpthNm"), "공고 본문 파일");
            }
            case MSIT -> {
                int i = 0;
                for (JsonNode f : n.path("files")) {
                    JsonNode file = f.has("file") ? f.path("file") : f;
                    add(out, text(file, "fileName"), text(file, "fileUrl"), "첨부 " + (++i));
                }
            }
            default -> {
            }
        }
        return new ArrayList<>(out.values());
    }

    private static void add(Map<String, Attachment> out, String name, String url, String fallbackName) {
        if (url == null) {
            return;
        }
        url = url.strip();
        String lower = url.toLowerCase(Locale.ROOT);
        if (!(lower.startsWith("https://") || lower.startsWith("http://")) || out.containsKey(url)) {
            return;
        }
        String shown = name == null || name.isBlank() ? fallbackName : name.strip();
        out.put(url, new Attachment(shown, url, ext(name)));
    }

    /** 파일 이름의 확장자(소문자). 모르면 null. */
    static String ext(String name) {
        if (name == null) {
            return null;
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return null;
        }
        String e = name.substring(dot + 1).strip().toLowerCase(Locale.ROOT);
        return e.matches("[a-z0-9]{1,5}") ? e : null;
    }

    private static String[] split(String s) {
        return s == null ? new String[0] : s.split("@");
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        if (!v.isString()) {
            return null;
        }
        String s = v.asString().strip();
        return s.isEmpty() ? null : s;
    }
}
