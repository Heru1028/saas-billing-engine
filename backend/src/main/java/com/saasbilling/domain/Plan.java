package com.saasbilling.domain;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "plans")
public class Plan {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true, length = 32)
    private PlanCode code;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "monthly_price_cents", nullable = false)
    private int monthlyPriceCents;

    @Column(name = "monthly_event_limit", nullable = false)
    private long monthlyEventLimit;

    @Column(name = "stripe_price_id", length = 120)
    private String stripePriceId;

    public UUID getId() { return id; }
    public PlanCode getCode() { return code; }
    public String getName() { return name; }
    public int getMonthlyPriceCents() { return monthlyPriceCents; }
    public long getMonthlyEventLimit() { return monthlyEventLimit; }
    public String getStripePriceId() { return stripePriceId; }
}
