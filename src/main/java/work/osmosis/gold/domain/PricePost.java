package work.osmosis.gold.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;

/**
 * One post on the Syndicate's page and what its picture says. A post whose picture could not be read (a holiday
 * greeting, or a design the reader does not know) is kept too, with no prices, so it is not fetched again.
 */
@Entity
public class PricePost {

    // Facebook's id for the post.
    @Id
    @Column(length = 40)
    private String id;

    // Facebook's id for the picture, as in https://www.facebook.com/photo/?fbid=…
    @Column(length = 40)
    private String photoId;

    // When Facebook says it was posted.
    private Instant postedAt;

    // The Amman time printed on the picture, the Syndicate's own time for the prices.
    private LocalDateTime stampedAt;

    // JOD per gram, as printed: three decimals.
    @Column(precision = 9, scale = 3) private BigDecimal k24Sell;
    @Column(precision = 9, scale = 3) private BigDecimal k24Buy;
    @Column(precision = 9, scale = 3) private BigDecimal k21Sell;
    @Column(precision = 9, scale = 3) private BigDecimal k21Buy;
    @Column(precision = 9, scale = 3) private BigDecimal k18Sell;
    @Column(precision = 9, scale = 3) private BigDecimal k18Buy;

    // The picture's file name in the data folder.
    @Column(length = 100)
    private String imageFile;

    protected PricePost() {
    }

    public PricePost(String id, String photoId, Instant postedAt, String imageFile) {
        this.id = id;
        this.photoId = photoId;
        this.postedAt = postedAt;
        this.imageFile = imageFile;
    }

    public void setPrices(LocalDateTime stampedAt, BigDecimal k24Sell, BigDecimal k24Buy, BigDecimal k21Sell,
            BigDecimal k21Buy, BigDecimal k18Sell, BigDecimal k18Buy) {
        this.stampedAt = stampedAt;
        this.k24Sell = k24Sell;
        this.k24Buy = k24Buy;
        this.k21Sell = k21Sell;
        this.k21Buy = k21Buy;
        this.k18Sell = k18Sell;
        this.k18Buy = k18Buy;
    }

    /** False for a post whose picture had no prices on it, or none that could be read safely. */
    public boolean hasPrices() { return k21Sell != null; }

    public String getId() { return id; }
    public String getPhotoId() { return photoId; }
    public Instant getPostedAt() { return postedAt; }
    public LocalDateTime getStampedAt() { return stampedAt; }
    public BigDecimal getK24Sell() { return k24Sell; }
    public BigDecimal getK24Buy() { return k24Buy; }
    public BigDecimal getK21Sell() { return k21Sell; }
    public BigDecimal getK21Buy() { return k21Buy; }
    public BigDecimal getK18Sell() { return k18Sell; }
    public BigDecimal getK18Buy() { return k18Buy; }
    public String getImageFile() { return imageFile; }
}
