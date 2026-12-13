package com.booki.service;

import com.booki.dto.SkillResponse;
import com.booki.dto.SkillTemplateResponse;
import com.booki.dto.UserSkillRequest;
import com.booki.dto.UserSkillResponse;

import java.util.List;

/** Core skills plus the user's own (ADR-036). */
public interface SkillService {

    /** Core skills first, then the user's own. */
    List<SkillResponse> list(Long userId);

    SkillTemplateResponse template();

    UserSkillResponse get(Long userId, Long id);

    UserSkillResponse create(Long userId, UserSkillRequest request);

    UserSkillResponse update(Long userId, Long id, UserSkillRequest request);

    void delete(Long userId, Long id);
}
