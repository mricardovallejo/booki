package com.booki.controller;

import com.booki.dto.SkillResponse;
import com.booki.dto.SkillTemplateResponse;
import com.booki.dto.UserSkillRequest;
import com.booki.dto.UserSkillResponse;
import com.booki.util.SecurityUtil;
import com.booki.service.SkillService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Skills (ADR-035, ADR-036): the core skills, read-only, plus the user's own,
 * editable. Contract: docs/openapi.yaml, tag "Skills".
 */
@RestController
@RequestMapping("/api/skills")
@RequiredArgsConstructor
public class SkillController {

    private final SkillService skillService;

    @GetMapping
    public ResponseEntity<List<SkillResponse>> list() {
        return ResponseEntity.ok(skillService.list(SecurityUtil.currentUserId()));
    }

    @GetMapping("/template")
    public ResponseEntity<SkillTemplateResponse> template() {
        return ResponseEntity.ok(skillService.template());
    }

    @GetMapping("/{id}")
    public ResponseEntity<UserSkillResponse> get(@PathVariable Long id) {
        return ResponseEntity.ok(skillService.get(SecurityUtil.currentUserId(), id));
    }

    @PostMapping
    public ResponseEntity<UserSkillResponse> create(@Valid @RequestBody(required = false) UserSkillRequest request) {
        UserSkillRequest body = request != null ? request : new UserSkillRequest();
        return ResponseEntity.status(HttpStatus.CREATED).body(skillService.create(SecurityUtil.currentUserId(), body));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<UserSkillResponse> update(@PathVariable Long id, @Valid @RequestBody UserSkillRequest request) {
        return ResponseEntity.ok(skillService.update(SecurityUtil.currentUserId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        skillService.delete(SecurityUtil.currentUserId(), id);
        return ResponseEntity.noContent().build();
    }
}
