package work.osmosis.gold.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Gold you bought: how many grams of which karat, what you paid for them all, and when. Personal, so only signed-in
 * visitors see these (the login wall in application.yml), unlike the prices.
 */
@Entity
public class Purchase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // The day you bought it.
    private LocalDate boughtOn;

    // k24, k21 or k18, as the prices name them.
    @Column(length = 3)
    private String karat;

    @Column(precision = 10, scale = 3)
    private BigDecimal grams;

    // What you paid in all, in dinars.
    @Column(precision = 12, scale = 3)
    private BigDecimal paid;

    // When it was added, so two purchases on one day keep the order you added them in.
    private Instant addedAt;

    // When you deleted it, or null. A deleted purchase leaves the list but stays stored, so one deleted by mistake
    // can be put back.
    private Instant deletedAt;

    protected Purchase() {
    }

    public Purchase(LocalDate boughtOn, String karat, BigDecimal grams, BigDecimal paid, Instant addedAt) {
        this.boughtOn = boughtOn;
        this.karat = karat;
        this.grams = grams;
        this.paid = paid;
        this.addedAt = addedAt;
    }

    /** A corrected purchase keeps its place: only what was typed changes, not when it was added. */
    public void correct(LocalDate boughtOn, String karat, BigDecimal grams, BigDecimal paid) {
        this.boughtOn = boughtOn;
        this.karat = karat;
        this.grams = grams;
        this.paid = paid;
    }

    public void delete(Instant at) {
        this.deletedAt = at;
    }

    public Long getId() { return id; }
    public LocalDate getBoughtOn() { return boughtOn; }
    public String getKarat() { return karat; }
    public BigDecimal getGrams() { return grams; }
    public BigDecimal getPaid() { return paid; }
    public Instant getAddedAt() { return addedAt; }
    public Instant getDeletedAt() { return deletedAt; }
}
