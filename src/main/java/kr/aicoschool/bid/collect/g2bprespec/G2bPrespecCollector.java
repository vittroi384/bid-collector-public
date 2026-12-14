package kr.aicoschool.bid.collect.g2bprespec;

import kr.aicoschool.bid.collect.*;
import kr.aicoschool.bid.collect.datagokr.DataGoKr;
import kr.aicoschool.bid.collect.g2b.GangwonEdu;
import kr.aicoschool.bid.config.BidProperties;
import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;
import kr.aicoschool.bid.notice.Tags;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 조달청 나라장터 사전규격정보서비스 (data.go.kr 15129437, HrcspSsstndrdInfoService).
 * - 본공고 전에 사업 내용·예산이 먼저 공개된다. 모든 건에 "사전규격", swBizObjYn=Y 면 "SW사업" 표시.
 * - 오퍼레이션은 명세에서 이름을 확인한 용역 목록(getPublicPrcureThngInfoServc)만 부른다(회사 업종이 주로 용역).
 *   물품 등 다른 업무구분 오퍼레이션 이름은 [미확인]이라 넣지 않았다.
 * - 요청은 입찰공고와 같은 inqryDiv=1·inqryBgnDt·inqryEndDt(yyyyMMddHHmm). 실제로 3일 구간이 됨을 확인. 7일씩 자르는 것은 입찰공고 공지에 맞춘 것.
 * - 응답 필드(실제 응답 2026-12-14로 확인): bfSpecRgstNo(사전규격등록번호), prdctClsfcNoNm(사업명, 앞에 공백이 붙어 올 수 있음),
 *   bsnsDivNm(일반용역 등), orderInsttNm(발주기관), rlDminsttNm(실수요기관), rcptDt(접수일시), opninRgstClseDt(의견등록마감일시),
 *   asignBdgtAmt(배정예산액), swBizObjYn(Y/N). body.items 는 평평한 배열.
 * - 상세 페이지 주소 필드가 없고, 문서에 나온 주소 규칙도 없어 비워 둔다(규격서 파일 주소 specDocFileUrl1 만 있음).
 * - 공고 키: bfSpecRgstNo 그대로(예 R26BD00314930). 입찰공고의 bfSpecRgstNo 와 같은 값이라 나중에 두 건을 이을 수 있다.
 * - 호출 수: 1시간 구간이면 보통 1쪽(하루 24번 안팎). 한도 1,000번/일.
 */
@Component
public class G2bPrespecCollector implements SourceCollector {

    static final String BASE = "https://apis.data.go.kr/1230000/ao/HrcspSsstndrdInfoService";
    static final String OPERATION = "getPublicPrcureThngInfoServc";
    private static final int ROWS = 100;
    private static final Duration MAX_SPAN = Duration.ofDays(7);

    private final RestClient http;
    private final JsonMapper json;
    private final BidProperties props;

    public G2bPrespecCollector(RestClient publicApiClient, JsonMapper json, BidProperties props) {
        this.http = publicApiClient;
        this.json = json;
        this.props = props;
    }

    @Override
    public Source source() {
        return Source.G2B_PRESPEC;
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
    public List<NoticeDraft> fetch(CollectWindow window) {
        List<NoticeDraft> out = new ArrayList<>();
        for (CollectWindow part : window.split(MAX_SPAN)) {
            int page = 1;
            while (true) {
                int pageNo = page;
                String body = Retry.call("나라장터 사전규격 용역 " + pageNo + "쪽",
                        () -> DataGoKr.get(http, uri(part, pageNo), "나라장터 사전규격"));
                JsonNode res = parseResponse(body);
                List<JsonNode> items = Parse.items(res.path("body").path("items"));
                for (JsonNode item : items) {
                    out.add(toDraft(item));
                }
                if (items.isEmpty() || page * ROWS >= res.path("body").path("totalCount").asInt(0)) {
                    break;
                }
                page++;
            }
        }
        return out;
    }

    URI uri(CollectWindow w, int page) {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(props.zone());
        return UriComponentsBuilder.fromUriString(BASE + "/" + OPERATION)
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

    JsonNode parseResponse(String body) {
        return DataGoKr.standard("나라장터 사전규격", json, body, List.of("00"));
    }

    NoticeDraft toDraft(JsonNode item) {
        List<String> tags = new ArrayList<>(List.of(Tags.PRESPEC));
        if ("Y".equalsIgnoreCase(Parse.text(item, "swBizObjYn"))) {
            tags.add(Tags.SW_BIZ);
        }
        // 강원교육: 사전규격 원본에는 기관코드가 없어 발주기관·실수요기관 이름만 본다
        if (GangwonEdu.matches(Parse.text(item, "orderInsttNm"), null) || GangwonEdu.matches(Parse.text(item, "rlDminsttNm"), null)) {
            tags.add(Tags.GANGWON_EDU);
        }
        return new NoticeDraft(
                Source.G2B_PRESPEC,
                Parse.text(item, "bfSpecRgstNo"),
                Parse.text(item, "prdctClsfcNoNm"),
                Parse.text(item, "orderInsttNm"),
                Parse.text(item, "rlDminsttNm"),
                Parse.text(item, "bsnsDivNm") == null ? "사전규격" : Parse.text(item, "bsnsDivNm") + " · 사전규격",
                null,
                Parse.instant(Parse.text(item, "rcptDt"), props.zone()),
                Parse.deadline(Parse.text(item, "opninRgstClseDt"), props.zone()),
                null,
                Parse.amount(Parse.text(item, "asignBdgtAmt")),
                item.toString(),
                tags);
    }
}
