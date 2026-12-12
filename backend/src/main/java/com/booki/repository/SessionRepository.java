package com.booki.repository;

import com.booki.domain.Session;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SessionRepository extends JpaRepository<Session, Long> {
    List<Session> findByUserIdOrderByCreatedAtDesc(Long userId);
    Optional<Session> findByIdAndUserId(Long id, Long userId);
    List<Session> findByDocumentId(Long documentId);
    void deleteByDocumentId(Long documentId);
    boolean existsByAiProfileId(Long aiProfileId);

    /**
     * Unlinks sessions from a deleted agent; they keep their snapshot. Done in
     * code rather than relying on the FK's ON DELETE SET NULL, so it also holds
     * on schemas Hibernate generates (tests) and the persistence context stays
     * consistent.
     */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query(value = "update sessions set agent_id = null where agent_id = :agentId", nativeQuery = true)
    int unlinkAgent(@org.springframework.data.repository.query.Param("agentId") Long agentId);
}
