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

    /** Caddy forward_auth 용: 관리자로 로그인한 사람만 /grafana/ 로 통과(로그인 안 했으면 로그인 화면으로, 관리자가 아니면 403). */
    @GetMapping("/ops/grafana-auth")
    @PreAuthorize("hasRole('ADMIN')")
    public org.springframework.http.ResponseEntity<Void> grafanaAuth() {
        return org.springframework.http.ResponseEntity.noContent().build();
    }

    @GetMapping("/api/ops/collect-alerts")
    @PreAuthorize("hasRole('ADMIN')")
    public Alerts collectAlerts() {
        return new Alerts(health.alerts());
    }
}
