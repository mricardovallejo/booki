package com.booki.controller;

import com.booki.dto.AgentRequest;
import com.booki.dto.AgentResponse;
import com.booki.dto.AgentSummaryResponse;
import com.booki.dto.AgentTemplateResponse;
import com.booki.dto.SetDefaultAgentRequest;
import com.booki.service.AgentService;
import com.booki.util.SecurityUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Agents (ADR-035). Contract: docs/openapi.yaml, tag "Agents". */
@RestController
@RequestMapping("/api/agents")
@RequiredArgsConstructor
public class AgentController {

    private final AgentService agentService;

    @GetMapping
    public ResponseEntity<List<AgentSummaryResponse>> list() {
        return ResponseEntity.ok(agentService.list(SecurityUtil.currentUserId()));
    }

    @GetMapping("/template")
    public ResponseEntity<AgentTemplateResponse> template() {
        return ResponseEntity.ok(agentService.template());
    }

    @PutMapping("/default")
    public ResponseEntity<List<AgentSummaryResponse>> setDefault(@RequestBody SetDefaultAgentRequest request) {
        return ResponseEntity.ok(agentService.setDefault(SecurityUtil.currentUserId(), request.getAgentId()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AgentResponse> get(@PathVariable Long id) {
        return ResponseEntity.ok(agentService.get(SecurityUtil.currentUserId(), id));
    }

    @PostMapping
    public ResponseEntity<AgentResponse> create(@Valid @RequestBody(required = false) AgentRequest request) {
        AgentRequest body = request != null ? request : new AgentRequest();
        return ResponseEntity.status(HttpStatus.CREATED).body(agentService.create(SecurityUtil.currentUserId(), body));
    }

    @PostMapping("/{id}/duplicate")
    public ResponseEntity<AgentResponse> duplicate(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.CREATED).body(agentService.duplicate(SecurityUtil.currentUserId(), id));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<AgentResponse> update(@PathVariable Long id, @Valid @RequestBody AgentRequest request) {
        return ResponseEntity.ok(agentService.update(SecurityUtil.currentUserId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        agentService.delete(SecurityUtil.currentUserId(), id);
        return ResponseEntity.noContent().build();
    }
}
