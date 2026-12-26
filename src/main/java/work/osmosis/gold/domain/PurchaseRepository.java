package work.osmosis.gold.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PurchaseRepository extends JpaRepository<Purchase, Long> {

    List<Purchase> findAllByDeletedAtIsNullOrderByBoughtOnDescAddedAtDesc();

    Optional<Purchase> findByIdAndDeletedAtIsNull(long id);
}
