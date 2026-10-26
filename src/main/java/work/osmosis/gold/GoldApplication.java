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
        // Facebook sent the VPS's IPv4 address to its login page after the history was collected through it
        // (2026-10-26), while IPv6 still got the page. Set before any lookup, or the JVM has already chosen IPv4.
        System.setProperty("java.net.preferIPv6Addresses", "true");
        SpringApplication.run(GoldApplication.class, args);
    }
}
