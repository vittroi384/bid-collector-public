package kr.aicoschool.bid.collect;

import kr.aicoschool.bid.notice.Source;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CollectionRunRepository extends JpaRepository<CollectionRun, Long> {

    Optional<CollectionRun> findFirstBySourceAndStatusOrderByWindowToDesc(Source source, CollectionRun.Status status);

    List<CollectionRun> findByStatus(CollectionRun.Status status);
}
