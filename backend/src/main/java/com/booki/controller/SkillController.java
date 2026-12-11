package com.booki.controller;

import com.booki.agent.SkillCatalog;
import com.booki.dto.SkillResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Skills (ADR-035) — read-only. Contract: docs/openapi.yaml, tag "Skills". */
@RestController
@RequestMapping("/api/skills")
@RequiredArgsConstructor
public class SkillController {

    private final SkillCatalog skillCatalog;

    @GetMapping
    public ResponseEntity<List<SkillResponse>> list() {
        return ResponseEntity.ok(skillCatalog.all().stream().map(SkillResponse::of).toList());
    }
}
