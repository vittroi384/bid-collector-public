package kr.aicoschool.bid.company;

import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EligibilityTest {

    private static final String RAW = """
            {"bidNtceNo":"X","_licenseLimits":[{"group":"1","name":"소프트웨어사업자/1468"},
              {"group":"2","name":"정보통신공사업/0036"},{"group":"2","name":"전기공사업/0037"}],
             "_regions":["강원특별자치도"]}""";

    private static CompanyProfile company(List<String> licenses, List<String> regions) {
        return new CompanyProfile(licenses, regions, List.of(), List.of(), true, true, null, null);
    }

    @Test
    void 제한이_없으면_표시_없음() {
        assertThat(Eligibility.judge("{\"bidNtceNo\":\"X\"}", company(List.of(), List.of("강원"))).tag()).isNull();
        assertThat(Eligibility.judge("not json", company(List.of(), List.of("강원"))).tag()).isNull();
    }

    @Test
    void 면허를_안_적었으면_면허_확인() {
        var r = Eligibility.judge(RAW, company(List.of(), List.of("강원")));
        assertThat(r.tag()).isEqualTo(Tags.LICENSE_CHECK);
        assertThat(r.licenseGroups()).containsExactly(List.of("소프트웨어사업자/1468"), List.of("정보통신공사업/0036", "전기공사업/0037"));
    }

    @Test
    void 그룹_하나를_다_가지면_자격_맞음_이름이나_코드만_적어도() {
        assertThat(Eligibility.judge(RAW, company(List.of("소프트웨어사업자"), List.of("강원"))).tag()).isEqualTo(Tags.ELIGIBLE);
        assertThat(Eligibility.judge(RAW, company(List.of("1468"), List.of("강원"))).tag()).isEqualTo(Tags.ELIGIBLE);
        assertThat(Eligibility.judge(RAW, company(List.of("소프트웨어 사업자/1468"), List.of("강원"))).tag()).isEqualTo(Tags.ELIGIBLE);
        // 그룹 2는 두 면허 모두 있어야
        assertThat(Eligibility.judge(RAW, company(List.of("정보통신공사업/0036"), List.of("강원"))).tag()).isEqualTo(Tags.INELIGIBLE);
        assertThat(Eligibility.judge(RAW, company(List.of("0036", "0037"), List.of("강원"))).tag()).isEqualTo(Tags.ELIGIBLE);
    }

    @Test
    void 지역이_안_맞으면_면허가_있어도_자격_없음() {
        var r = Eligibility.judge(RAW, company(List.of("1468"), List.of("서울")));
        assertThat(r.tag()).isEqualTo(Tags.INELIGIBLE);
        assertThat(r.reasons().getFirst()).contains("참가 가능 지역");
    }

    @Test
    void 지역_제한만_있고_맞으면_자격_맞음() {
        String raw = "{\"_regions\":[\"강원특별자치도\",\"경기도\"]}";
        assertThat(Eligibility.judge(raw, company(List.of(), List.of("강원"))).tag()).isEqualTo(Tags.ELIGIBLE);
    }
}
