package kr.aicoschool.bid.user;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Locale;

@Entity
@Table(name = "app_user")
public class AppUser {

    public enum Role { ADMIN, MEMBER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String username;
    private String passwordHash;
    private String displayName;
    @Enumerated(EnumType.STRING)
    private Role role;
    private boolean active;
    private Instant createdAt;

    protected AppUser() {
    }

    public AppUser(String username, String passwordHash, String displayName, Role role, Instant now) {
        this.username = normalize(username);
        this.passwordHash = passwordHash;
        this.displayName = displayName.strip();
        this.role = role;
        this.active = true;
        this.createdAt = now;
    }

    public static String normalize(String username) {
        return username.strip().toLowerCase(Locale.ROOT);
    }

    public void setActive(boolean active) { this.active = active; }
    public void setRole(Role role) { this.role = role; }
    public void setDisplayName(String displayName) { this.displayName = displayName.strip(); }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public String getDisplayName() { return displayName; }
    public Role getRole() { return role; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
