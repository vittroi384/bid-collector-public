package kr.aicoschool.bid.web;

import kr.aicoschool.bid.deal.DealStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** 통계 계산(순수 함수, DB 없이 테스트). */
public final class StatsMath {

    public record Change(long dealId, DealStatus to, Instant at) {
    }

    private StatsMath() {
    }

    /** 수주율 = 수주 / (수주 + 탈락). 결과가 하나도 없으면 null(0% 와 구분). 포기는 안 넣는다(내지 않은 것). */
    public static Double winRate(long won, long lost) {
        long decided = won + lost;
        return decided == 0 ? null : (double) won / decided;
    }

    /**
     * 단계별 평균 머문 날수. 한 딜의 기록을 시각 순으로 보고, 어떤 단계에 들어간 때부터 다음 단계로 옮긴 때까지를 그 단계의 시간으로 센다.
     * 아직 그 단계에 있는 딜은 세지 않는다(끝난 구간만). 끝 단계(수주·탈락·포기)는 머무는 개념이 없어 뺀다.
     * changes 는 dealId, 시각 순으로 정렬돼 있어야 한다.
     */
    public static Map<DealStatus, Double> avgDaysInStage(List<Change> changes) {
        Map<DealStatus, long[]> acc = new EnumMap<>(DealStatus.class);   // [합계 초, 횟수]
        for (int i = 0; i + 1 < changes.size(); i++) {
            Change cur = changes.get(i);
            Change next = changes.get(i + 1);
            if (cur.dealId() != next.dealId() || cur.to().isClosed()) {
                continue;
            }
            long secs = Math.max(0, Duration.between(cur.at(), next.at()).getSeconds());
            long[] a = acc.computeIfAbsent(cur.to(), k -> new long[2]);
            a[0] += secs;
            a[1]++;
        }
        Map<DealStatus, Double> out = new EnumMap<>(DealStatus.class);
        acc.forEach((s, a) -> out.put(s, Math.round(a[0] / 86400.0 / a[1] * 10) / 10.0));
        return out;
    }
}
