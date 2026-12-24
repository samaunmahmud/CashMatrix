package com.expensetracker.expensetracker.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Someone the user splits bills with.
 *
 * <p>A name, not an account. Most people splitting the groceries are not going to sign up to
 * somebody else's expense tracker, and asking them to is how a feature like this goes unused.
 */
@Entity
@Table(name = "housemates",
        uniqueConstraints = @UniqueConstraint(name = "housemates_user_name",
                columnNames = {"user_id", "name"}))
@Getter
@Setter
@NoArgsConstructor
public class Housemate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
