package kr.aicoschool.bid.deal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DealNoteRepository extends JpaRepository<DealNote, Long> {

    List<DealNote> findByDealIdOrderByCreatedAtAscIdAsc(long dealId);
}
