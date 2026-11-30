package com.trabalhaki.backend.controller;

import com.trabalhaki.backend.dto.skill.ResolveSkillsRequest;
import com.trabalhaki.backend.dto.skill.SkillResolveItemResponse;
import com.trabalhaki.backend.dto.skill.SkillSearchItemResponse;
import com.trabalhaki.backend.service.SkillNormalizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/skills")
@RequiredArgsConstructor
@Tag(name = "Skills", description = "Busca semântica, autocomplete com sinônimos e normalização de competências")
public class SkillController {

    private final SkillNormalizationService skillNormalizationService;

    @GetMapping("/search")
    @Operation(summary = "Busca competências canônicas e sinônimos para autocomplete")
    public ResponseEntity<List<SkillSearchItemResponse>> searchSkills(
            @RequestParam(name = "q", required = false, defaultValue = "") String query,
            @RequestParam(name = "limit", required = false, defaultValue = "10") int limit
    ) {
        return ResponseEntity.ok(skillNormalizationService.searchSkills(query, limit));
    }

    @PostMapping("/resolve")
    @Operation(summary = "Resolve ou cria competências normalizadas a partir de textos digitados")
    public ResponseEntity<List<SkillResolveItemResponse>> resolveSkills(
            @Valid @RequestBody ResolveSkillsRequest request
    ) {
        return ResponseEntity.ok(skillNormalizationService.resolveSkills(request.skills()));
    }
}
