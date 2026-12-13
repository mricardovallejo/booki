package com.booki.repository;

import com.booki.domain.UserSkill;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserSkillRepository extends JpaRepository<UserSkill, Long> {

    List<UserSkill> findByUserIdOrderByIdAsc(Long userId);

    Optional<UserSkill> findByIdAndUserId(Long id, Long userId);

    boolean existsByUserIdAndKey(Long userId, String key);

    List<UserSkill> findByUserIdAndKeyIn(Long userId, Collection<String> keys);
}
