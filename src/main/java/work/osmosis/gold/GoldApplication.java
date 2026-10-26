package work.osmosis.gold;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * gold.example.test — the official Jordanian gold prices, as the Jewelers Syndicate posts them.
 *
 * <p>The Syndicate publishes its prices only as a picture on its Facebook page, a few times a day. Gold checks
 * the page, reads the prices off each new picture, keeps the picture and the numbers, and tells the phone.
 */
@SpringBootApplication
@EnableScheduling
public class GoldApplication {
    public static void main(String[] args) {
        SpringApplication.run(GoldApplication.class, args);
    }
}
