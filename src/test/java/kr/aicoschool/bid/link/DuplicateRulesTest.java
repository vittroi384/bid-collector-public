package kr.aicoschool.bid.link;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** 제목·기관·마감은 실제 수집한 공고(12-14 실데이터 DB)에서 그대로 옮겼다. */
class DuplicateRulesTest {

    private static DuplicateRules.Item item(long id, String source, String title, String org, String demand, String deadline) {
        return new DuplicateRules.Item(id, source, title, org, demand, deadline == null ? null : Instant.parse(deadline));
    }

    @Test
    void 제목_정규화() {
        assertThat(DuplicateRules.normalizeTitle("[강원] 2027년 석탄산업전환지역 창업활성화 지원사업 모집 공고"))
                .isEqualTo("석탄산업전환지역창업활성화지원사업");
        assertThat(DuplicateRules.normalizeTitle("2027년 「ICT 학점연계 프로젝트 인턴십」 사업 공고")).isEqualTo("ict학점연계프로젝트인턴십사업");
        assertThat(DuplicateRules.normalizeTitle("2026년도 찾아가는 노무서비스 지원(방문) 공고")).isEqualTo("찾아가는노무서비스지원");
        assertThat(DuplicateRules.normalizeTitle("[KEA] 26년 IoT가전 개발 수정공고")).isEqualTo("iot가전개발");
    }

    @Test
    void 기관_유형_말은_기관으로_안_친다() {
        assertThat(DuplicateRules.orgKeys("(재)인천테크노파크", "공공기관")).containsExactly("인천테크노파크");
        assertThat(DuplicateRules.orgKeys("중소벤처기업부 장관", "직접수행")).containsExactly("중소벤처기업부");
    }

    @Test
    void 같은_사업을_묶는다_기업마당과_KStartup() {
        assertThat(DuplicateRules.same(
                item(100, "BIZINFO", "2027년 창업중심대학 신규 주관기관 모집 공고", "중소벤처기업부", "창업진흥원", "2026-12-23T14:59:00Z"),
                item(3024, "KSTARTUP", "2027년 창업중심대학 신규 주관기관 모집공고", "중소벤처기업부", "공공기관", "2026-12-23T14:59:00Z"))).isTrue();
        assertThat(DuplicateRules.same(
                item(109, "BIZINFO", "[인천] 인천스타트업파크 부스트 스타트업(MWC 2027) 참가기업 모집 공고", "인천광역시", "인천테크노파크", "2026-12-21T14:59:00Z"),
                item(3025, "KSTARTUP", "인천스타트업파크 부스트 스타트업 MWC 2027 참가기업 모집공고", "(재)인천테크노파크", "공공기관", "2026-12-21T14:59:00Z"))).isTrue();
    }

    @Test
    void 마감이_한쪽에_없으면_제목이_더_비슷해야_묶는다() {
        // 기업마당·강원도청: 강원도청 RSS 는 마감이 없다
        assertThat(DuplicateRules.same(
                item(20, "BIZINFO", "[강원] 2027년 석탄산업전환지역 창업활성화 지원사업 모집 공고", "강원특별자치도", "강원특별자치도경제진흥원", "2027-01-08T14:59:00Z"),
                item(2945, "GWD", "2027년 석탄산업전환지역 창업활성화 지원사업 모집 공고", "강원특별자치도", "폐광지역지원과", null))).isTrue();
        // 기업마당·강원TP: 0.89
        assertThat(DuplicateRules.same(
                item(639, "BIZINFO", "[강원] 2026년 지역 디지털 품질역량강화사업 컨설팅 및 테스팅 지원사업 모집 공고", "과학기술정보통신부", "강원테크노파크", null),
                item(2961, "GWTP", "강원 지역 디지털 품질역량강화사업 컨설팅 및 테스팅 지원기업 모집 공고", "강원테크노파크", "강원디지털혁신센터 DX지원팀", null))).isTrue();
    }

    @Test
    void 운영기관이_다르면_제목이_같아도_안_묶는다() {
        // 청년일자리도약장려금: 운영기관마다 따로 올리는 다른 공고
        assertThat(DuplicateRules.same(
                item(794, "BIZINFO", "2026년 청년일자리 도약장려금 참여기업 모집 공고", "고용노동부", "스탭스", null),
                item(3102, "KSTARTUP", "[종로여성인력개발센터] 2026년 청년일자리도약장려금 참여기업 모집 공고", "(사)여성중앙회 종로여성인력개발센터", "민간", "2026-12-31T14:59:00Z"))).isFalse();
        // 경남 원스톱 지원센터 ≠ 중기부 전국 공고
        assertThat(DuplicateRules.same(
                item(222, "BIZINFO", "[경남] 스타트업 원스톱 지원센터 참여기업 모집 공고", "경상남도", "경남창조경제혁신센터", null),
                item(3091, "KSTARTUP", "2026년 스타트업  원스톱 지원센터 참여기업 모집공고", "중소벤처기업부장관", "공공기관", "2026-12-31T14:59:00Z"))).isFalse();
        // 해수부 공모 ≠ 시군 사업
        assertThat(DuplicateRules.same(
                item(3179, "MOEF", "청년어촌정착지원사업", "해양수산부", null, "2025-12-04T14:59:00Z"),
                item(94, "BIZINFO", "[강원] 강릉시 2027년 청년어촌정착지원 사업 모집 공고", "강원특별자치도", "기초자치단체", "2026-12-14T14:59:00Z"))).isFalse();
    }

    @Test
    void 같은_출처끼리는_안_묶는다() {
        assertThat(DuplicateRules.same(
                item(1, "BIZINFO", "2026년 청년일자리도약장려금 참여기업 모집 공고", "고용노동부", "주식회사국제커리어", null),
                item(2, "BIZINFO", "2026년 청년일자리도약장려금 참여기업 모집 공고", "고용노동부", "주식회사국제커리어", null))).isFalse();
    }

    @Test
    void 차수_숫자가_다르면_안_묶는다() {
        assertThat(DuplicateRules.same(
                item(1, "BIZINFO", "2026년 강원 창업기업 성장지원사업 1차 모집 공고", "강원특별자치도", "강원테크노파크", null),
                item(2, "GWTP", "2026년 강원 창업기업 성장지원사업 2차 모집 공고", "강원테크노파크", "기업지원단", null))).isFalse();
    }

    @Test
    void 마감이_이틀_넘게_다르면_안_묶는다() {
        // 부산 에너지바우처: 보조금24 12-31, 기업마당 12-15 → 놓치더라도 안 묶음
        assertThat(DuplicateRules.same(
                item(2923, "GOV24", "부산시 소상공인 에너지바우처 지급", "부산광역시", null, "2026-12-31T14:59:00Z"),
                item(202, "BIZINFO", "[부산] 소상공인 에너지바우처 지급 시행 수정 공고", "부산광역시", "직접수행", "2026-12-15T14:59:00Z"))).isFalse();
    }

    @Test
    void 제목이_짧으면_판단하지_않는다() {
        assertThat(DuplicateRules.same(
                item(1, "BIZINFO", "공고 안내", "강원특별자치도", null, null),
                item(2, "GWD", "공고 안내", "강원특별자치도", null, null))).isFalse();
    }
}
