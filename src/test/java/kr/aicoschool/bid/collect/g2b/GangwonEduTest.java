package kr.aicoschool.bid.collect.g2b;

import kr.aicoschool.bid.notice.Tags;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 기관 이름은 실데이터 DB(12-14, 나라장터·사전규격)에서 본 그대로. 코드도 대부분 실데이터 값이고,
 * 7872030(간동중)·9012000(경남 고성)·8052000·ZY00099·C010001 은 시도별 앞자리만 맞춘 예시 코드다.
 */
class GangwonEduTest {

    @Test
    void 도교육청과_직속기관() {
        assertThat(GangwonEdu.matches("강원특별자치도교육청", "7801000")).isTrue();
        assertThat(GangwonEdu.matches("강원특별자치도교육청 강원특별자치도교육청교육연수원", null)).isTrue();
        assertThat(GangwonEdu.matches("강원특별자치도교육청 강원특별자치도교육청교육과학정보원", null)).isTrue();
        assertThat(GangwonEdu.matches("강원도교육청", null)).isTrue();
    }

    @Test
    void 교육지원청() {
        assertThat(GangwonEdu.matches("강원특별자치도교육청 강원특별자치도원주교육지원청", null)).isTrue();
        assertThat(GangwonEdu.matches("강원특별자치도속초양양교육지원청", null)).isTrue();
    }

    @Test
    void 학교_이름만으로도() {
        assertThat(GangwonEdu.matches("강원특별자치도교육청 강원특별자치도인제교육지원청 원통중학교", null)).isTrue();
        assertThat(GangwonEdu.matches("강원특별자치도 영월고등학교", null)).isTrue();
        assertThat(GangwonEdu.matches("강원명진학교", null)).isTrue();
        // 대학 부설이어도 고등학교면 학교
        assertThat(GangwonEdu.matches("강원대학교 부속기관 강원대학교사범대학부설고등학교", "C010392")).isTrue();
    }

    @Test
    void 기관코드_78_79는_이름이_없어도() {
        assertThat(GangwonEdu.matches(null, "7812096")).isTrue();
        assertThat(GangwonEdu.matches("", "7962034")).isTrue();
    }

    @Test
    void 대학교_대학병원_시청_평생교육원은_아니다() {
        assertThat(GangwonEdu.matches("강원대학교 강릉캠퍼스", "C011231")).isFalse();
        assertThat(GangwonEdu.matches("강원대학교병원", "Z003957")).isFalse();
        assertThat(GangwonEdu.matches("강원대학교치과병원", "ZY00028")).isFalse();
        assertThat(GangwonEdu.matches("강원대학교 산학협력단", "Z010852")).isFalse();
        assertThat(GangwonEdu.matches("강원특별자치도 강원도립대학교", "6530316")).isFalse();
        assertThat(GangwonEdu.matches("강원특별자치도 춘천시 평생교육원", "4181043")).isFalse();
        assertThat(GangwonEdu.matches("강원특별자치도 춘천시", null)).isFalse();
        assertThat(GangwonEdu.matches("조달청 강원지방조달청", "1230145")).isFalse();
        assertThat(GangwonEdu.matches("강원특별자치도 학교급식지원센터", null)).isFalse();
    }

    @Test
    void 다른_시도_교육청과_학교는_아니다() {
        assertThat(GangwonEdu.matches("경상남도교육청 경상남도고성교육지원청", "9012000")).isFalse();
        assertThat(GangwonEdu.matches("경기도 신성중학교", "ZY00099")).isFalse();
        assertThat(GangwonEdu.matches("충청북도교육청 충청북도제천교육청 홍광유치원", "8052000")).isFalse();
        assertThat(GangwonEdu.matches("전남대학교 부설학교 사범대학부설중학교", "C010001")).isFalse();
        assertThat(GangwonEdu.matches(null, null)).isFalse();
    }

    @Test
    void 나라장터_응답에서는_공고기관이나_수요기관_하나만_맞아도() {
        JsonMapper json = JsonMapper.builder().build();
        // 강원지방조달청이 대신 낸 강릉교육지원청 공고 (실데이터에서 본 조합)
        assertThat(G2bTagRules.tags(json.readTree("""
                {"ntceInsttNm":"조달청 강원지방조달청","ntceInsttCd":"1230145",
                 "dminsttNm":"강원특별자치도교육청 강원특별자치도강릉교육지원청","dminsttCd":"7832000"}""")))
                .containsExactly(Tags.GANGWON_EDU);
        // 간동중 같은 학교 소액수의 견적: 두 표시가 같이
        assertThat(G2bTagRules.tags(json.readTree("""
                {"ntceInsttNm":"강원특별자치도교육청 강원특별자치도화천교육지원청 간동중학교","ntceInsttCd":"7872030",
                 "cntrctCnclsMthdNm":"수의계약","sucsfbidMthdNm":"소액수의견적-소액수의견적(2인 이상 견적 제출)"}""")))
                .containsExactlyInAnyOrder(Tags.SMALL_CONTRACT, Tags.GANGWON_EDU);
        assertThat(G2bTagRules.tags(json.readTree("""
                {"ntceInsttNm":"조달청 강원지방조달청","ntceInsttCd":"1230145","dminsttNm":"강원대학교 강릉캠퍼스","dminsttCd":"C011231"}""")))
                .isEmpty();
    }
}
