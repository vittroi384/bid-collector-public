package kr.aicoschool.bid.deal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DealStatusHistoryRepository extends JpaRepository<DealStatusHistory, Long> {

    List<DealStatusHistory> findByDealIdOrderByChangedAtAscIdAsc(long dealId);

    List<DealStatusHistory> findAllByOrderByDealIdAscChangedAtAscIdAsc();
}
