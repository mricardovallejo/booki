package com.booki.repository;

import com.booki.domain.Agent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentRepository extends JpaRepository<Agent, Long> {

    List<Agent> findByUserIdOrderByIdAsc(Long userId);

    Optional<Agent> findByIdAndUserId(Long id, Long userId);
}
