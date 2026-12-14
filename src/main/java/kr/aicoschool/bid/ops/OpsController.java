package kr.aicoschool.bid.ops;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 관리자 화면의 "수집에 문제가 있어요" 띠. */
@RestController
public class OpsController {

    public record Alerts(List<CollectHealth.Alert> alerts) {
    }

    private final CollectHealth health;

    public OpsController(CollectHealth health) {
        this.health = health;
    }

    @GetMapping("/api/ops/collect-alerts")
    @PreAuthorize("hasRole('ADMIN')")
    public Alerts collectAlerts() {
        return new Alerts(health.alerts());
    }
}
