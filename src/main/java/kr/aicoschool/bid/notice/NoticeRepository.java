package kr.aicoschool.bid.notice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

    List<Notice> findBySourceAndSourceKeyIn(Source source, Collection<String> sourceKeys);
}
