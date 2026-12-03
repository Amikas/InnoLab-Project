package at.fhtw.ctfbackend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "onboarding_progress")
@Getter
@Setter
@NoArgsConstructor
public class OnboardingProgress {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    /**
     * JSON array of completed onboarding step wire names, e.g. {@code ["welcome","courses"]}.
     * The default also lets Hibernate add the column to existing tables without a
     * separate migration.
     */
    @Column(nullable = false, columnDefinition = "TEXT default '[]'")
    private String completedSteps = "[]";

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public OnboardingProgress(String username) {
        this.username = username;
    }
}
