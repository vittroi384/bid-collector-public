package kr.aicoschool.bid.collect.g2baward;

import kr.aicoschool.bid.award.Award;
import kr.aicoschool.bid.award.AwardStore;
import kr.aicoschool.bid.collect.*;
import kr.aicoschool.bid.collect.datagokr.DataGoKr;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.Source;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 조달청 나라장터 낙찰정보서비스 (data.go.kr 15129397, ScsbidInfoService) — 최종낙찰자 목록.
 * - 근거: 참고문서 `조달청_OpenAPI참고자료_나라장터_낙찰정보서비스_1.2_261110.docx` + 실제 응답(12-14, 용역·물품 3일 구간).
 * - 오퍼레이션: getScsbidListSttusServc(용역)·getScsbidListSttusThng(물품). 공사·외자는 회사 범위 밖이라 뺌.
 * - 요청: inqryDiv=1(등록일시) + inqryBgnDt·inqryEndDt(yyyyMMddHHmm). 명세는 "7일"이지만 입찰공고와 같이 정확히 7일도 막힐 수 있어 6일씩 자른다.
 * - 응답: {"response":{"header":{resultCode,resultMsg},"body":{"items":[..],"totalCount":N}}}. 낙찰 목록에는 공고기관 이름이 없고 수요기관(dminsttNm)만 있다.
 * - 개인정보: 대표자명·주소·전화·담당자(bidwinnrCeoNm·bidwinnrAdrs·bidwinnrTelNo·fnlSucsfCorpOfcl)는 원본에서도 빼고 저장한다.
 *   업체명·사업자번호는 업체 신원이라 남긴다.
 * - 활용신청이 승인 안 된 키면 게이트웨이가 20(접근 거부)·30(등록 안 된 키)을 준다 → 실패가 아니라 "건너뜀"으로 남긴다.
 * - 호출 수: 1시간 구간(겹침 포함 2시간)이면 용역·물품 각 보통 1쪽(하루 등록 약 230·120건, 3일 703·369건 기준) → 하루 50번 안팎. 한도 1,000번/일.
 */
@Component
public class G2bAwardCollector implements StoringCollector {

    static final String BASE = "https://apis.data.go.kr/1230000/as/ScsbidInfoService";
    static final Map<String, String> OPERATIONS = new LinkedHashMap<>(Map.of(
            "getScsbidListSttusServc", "용역",
            "getScsbidListSttusThng", "물품"));
    static final Duration MAX_SPAN = Duration.ofDays(6);
    static final List<String> PRIVATE_FIELDS = List.of("bidwinnrCeoNm", "bidwinnrAdrs", "bidwinnrTelNo", "fnlSucsfCorpOfcl");
    /** 승인 전 키로 부르면 오는 게이트웨이 코드: 20 서비스 접근 거부, 30 등록되지 않은 키 */
    private static final Pattern NOT_APPROVED = Pattern.compile("오류 (20|30)\\b");
    private static final int ROWS = 100;

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;
    private final AwardStore store;

    public G2bAwardCollector(RestClient publicApiClient, JsonMapper json, BidProperties props, AwardStore store) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
        this.store = store;
    }

    @Override
    public Source source() {
        return Source.G2B_AWARD;
    }

    @Override
    public boolean enabled() {
        return props.keys().dataGoKr() != null && !props.keys().dataGoKr().isBlank();
    }

    @Override
    public boolean usesWindow() {
        return true;
    }

    @Override
    public IngestService.Counts collect(CollectWindow window) {
        List<Award> out = new ArrayList<>();
        try {
            for (CollectWindow part : window.split(MAX_SPAN)) {
                for (var op : OPERATIONS.entrySet()) {
                    out.addAll(fetchAll(op.getKey(), op.getValue(), part));
                }
            }
        } catch (RuntimeException e) {
            if (notApproved(e)) {
                throw new CollectSkipped("낙찰정보 서비스 활용신청이 아직 승인되지 않았어요(data.go.kr 15129397). 승인되면 다음 수집부터 받아요");
            }
            throw e;
        }
        return store.upsert(out);
    }

    private List<Award> fetchAll(String operation, String division, CollectWindow part) {
        List<Award> out = new ArrayList<>();
        int page = 1;
        while (true) {
            int pageNo = page;
            String body = Retry.call("나라장터 낙찰 " + division + " " + pageNo + "쪽",
                    () -> DataGoKr.get(http, uri(operation, part, pageNo), "나라장터 낙찰"));
            JsonNode res = parseResponse(body);
            List<JsonNode> items = Parse.items(res.path("body").path("items"));
            for (JsonNode item : items) {
                Award a = toAward(item, division);
                if (a != null) {
                    out.add(a);
                }
            }
            if (items.isEmpty() || page * ROWS >= res.path("body").path("totalCount").asInt(0)) {
                return out;
            }
            page++;
        }
    }

    /** 원인 사슬 어디든 게이트웨이 20·30 이면 승인 전으로 본다(Retry 가 한 번 감싼다). */
    static boolean notApproved(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ApiException && t.getMessage() != null && NOT_APPROVED.matcher(t.getMessage()).find()) {
                return true;
            }
        }
        return false;
    }

    URI uri(String operation, CollectWindow w, int page) {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(props.zone());
        return UriComponentsBuilder.fromUriString(BASE + "/" + operation)
                .queryParam("serviceKey", "{key}")
                .queryParam("type", "json")
                .queryParam("inqryDiv", 1)
                .queryParam("inqryBgnDt", f.format(w.from()))
                .queryParam("inqryEndDt", f.format(w.to()))
                .queryParam("pageNo", page)
                .queryParam("numOfRows", ROWS)
                .encode()
                .buildAndExpand(Map.of("key", props.keys().dataGoKr()))
                .toUri();
    }

    /** 03(데이터 없음)은 빈 결과로 본다. */
    JsonNode parseResponse(String body) {
        return DataGoKr.standard("나라장터 낙찰", json, body, List.of("00", "03"));
    }

    /** 공고번호가 없으면 이을 수 없으니 버린다(null). */
    Award toAward(JsonNode item, String division) {
        String no = Parse.text(item, "bidNtceNo");
        String title = Parse.text(item, "bidNtceNm");
        if (no == null || title == null) {
            return null;
        }
        JsonNode clean = item.deepCopy();
        if (clean instanceof ObjectNode o) {
            PRIVATE_FIELDS.forEach(o::remove);
        }
        return new Award(no,
                orDefault(Parse.text(item, "bidNtceOrd"), "000"),
                orDefault(Parse.text(item, "bidClsfcNo"), "0"),
                orDefault(Parse.text(item, "rbidNo"), "000"),
                division,
                title,
                Parse.text(item, "dminsttNm"),
                Parse.text(item, "dminsttCd"),
                Parse.text(item, "bidwinnrNm"),
                bizno(Parse.text(item, "bidwinnrBizno")),
                Parse.amount(Parse.text(item, "sucsfbidAmt")),
                rate(Parse.text(item, "sucsfbidRate")),
                count(Parse.text(item, "prtcptCnum")),
                Parse.instant(Parse.text(item, "rlOpengDt"), props.zone()),
                date(Parse.text(item, "fnlSucsfDate")),
                Parse.instant(Parse.text(item, "rgstDt"), props.zone()),
                clean.toString());
    }

    private static String orDefault(String s, String d) {
        return s == null ? d : s;
    }

    /** 숫자만 남긴다. 10자리가 아니면 [미확인] 형식이라 받은 그대로 둔다. */
    static String bizno(String s) {
        if (s == null) {
            return null;
        }
        String digits = s.replaceAll("\\D", "");
        return digits.length() == 10 ? digits : s;
    }

    static BigDecimal rate(String s) {
        if (s == null) {
            return null;
        }
        try {
            BigDecimal v = new BigDecimal(s.replace("%", "").strip());
            return v.signum() > 0 && v.compareTo(BigDecimal.valueOf(1000)) < 0 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static Integer count(String s) {
        if (s == null) {
            return null;
        }
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final Pattern DATE = Pattern.compile("(\\d{4})-?(\\d{2})-?(\\d{2})");

    static LocalDate date(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = DATE.matcher(s);
        return m.find() ? LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))) : null;
    }
}
