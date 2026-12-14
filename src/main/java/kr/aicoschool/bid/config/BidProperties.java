package kr.aicoschool.bid.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

@ConfigurationProperties("bid")
public record BidProperties(ZoneId zone, Collect collect, Keys keys) {

    public record Collect(String cron, int firstLookbackDays, int overlapMinutes) {
    }

    public record Keys(String dataGoKr, String bizinfo, String kocca) {
    }
}
