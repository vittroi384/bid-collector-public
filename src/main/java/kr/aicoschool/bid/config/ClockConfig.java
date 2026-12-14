package kr.aicoschool.bid.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    /** 시각을 빈으로 받는다 → 테스트에서 시각을 고정할 수 있게 */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
