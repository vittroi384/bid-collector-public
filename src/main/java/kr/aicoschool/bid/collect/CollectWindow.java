package kr.aicoschool.bid.collect;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 이번에 모을 구간. 출처가 한 번에 받을 수 있는 길이를 넘으면 잘라서 쓴다. */
public record CollectWindow(Instant from, Instant to) {

    public List<CollectWindow> split(Duration max) {
        List<CollectWindow> parts = new ArrayList<>();
        Instant start = from;
        while (start.isBefore(to)) {
            Instant end = start.plus(max).isBefore(to) ? start.plus(max) : to;
            parts.add(new CollectWindow(start, end));
            start = end;
        }
        return parts;
    }
}
