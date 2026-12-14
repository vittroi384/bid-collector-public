package kr.aicoschool.bid.rule;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface KeywordRuleRepository extends JpaRepository<KeywordRule, Long> {

    List<KeywordRule> findAllByOrderByIdAsc();
}
