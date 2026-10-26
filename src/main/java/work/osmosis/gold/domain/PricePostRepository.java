package work.osmosis.gold.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PricePostRepository extends JpaRepository<PricePost, String> {

    List<PricePost> findAllByOrderByPostedAtAsc();

    boolean existsByPhotoId(String photoId);

    List<PricePost> findByK21SellIsNull();
}
