package com.trabalhaki.backend.service;

import com.trabalhaki.backend.domain.enums.SkillCategory;
import com.trabalhaki.backend.domain.model.Skill;
import com.trabalhaki.backend.domain.model.SkillAlias;
import com.trabalhaki.backend.dto.skill.SkillResolveItemResponse;
import com.trabalhaki.backend.dto.skill.SkillSearchItemResponse;
import com.trabalhaki.backend.exception.BusinessRuleException;
import com.trabalhaki.backend.repository.SkillAliasRepository;
import com.trabalhaki.backend.repository.SkillRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.text.similarity.JaroWinklerSimilarity;
import org.apache.commons.text.similarity.LevenshteinDistance;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class SkillNormalizationService {

    private static final Set<String> PT_LOWERCASE_CONNECTORS = Set.of(
            "de", "da", "do", "das", "dos", "e", "em", "ao", "a", "para", "com"
    );

    private static final JaroWinklerSimilarity JARO_WINKLER = new JaroWinklerSimilarity();
    private static final LevenshteinDistance LEVENSHTEIN = LevenshteinDistance.getDefaultInstance();

    private final SkillRepository skillRepository;
    private final SkillAliasRepository skillAliasRepository;
    private final SkillTextValidator skillTextValidator;

    @Value("${trabalhaki.skills.similarity-threshold:0.86}")
    private double similarityThreshold = 0.86;

    public record ResolutionResult(
            Skill skill,
            String matchedAlias,
            boolean createdNew,
            String resolutionType
    ) {}

    public String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        // Preserva '+' e '#' para linguagens como C++ e C#
        String cleaned = decomposed.replaceAll("[^a-z0-9+#\\s]", " ");
        return cleaned.replaceAll("\\s+", " ").trim();
    }

    public String compact(String normalized) {
        if (normalized == null || normalized.isEmpty()) {
            return "";
        }
        return normalized.replace(" ", "");
    }

    public String formatCanonicalName(String raw) {
        String collapsed = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (collapsed.isEmpty()) {
            return "";
        }

        // Preserva termos com caracteres especiais tech ou capitalização intencional (ex: C++, C#, GraphQL, iOS, Node.js)
        boolean hasSpecialTechSymbol = collapsed.contains("+") || collapsed.contains("#") || collapsed.contains(".");
        boolean isShortAcronym = collapsed.length() <= 5 && collapsed.equals(collapsed.toUpperCase(Locale.ROOT));
        boolean hasMixedCase = !collapsed.equals(collapsed.toLowerCase(Locale.ROOT))
                && !collapsed.equals(collapsed.toUpperCase(Locale.ROOT));
        if (hasSpecialTechSymbol || isShortAcronym || hasMixedCase) {
            return truncate(collapsed, 100);
        }

        String[] words = collapsed.toLowerCase(Locale.ROOT).split(" ");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            if (i > 0) sb.append(' ');
            if (i > 0 && PT_LOWERCASE_CONNECTORS.contains(w)) {
                sb.append(w);
            } else {
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return truncate(sb.toString(), 100);
    }

    @Transactional
    public Skill resolveOrCreateSkill(String rawInput) {
        return resolveOrCreateSkillDetailed(rawInput).skill();
    }

    @Transactional
    public ResolutionResult resolveOrCreateSkillDetailed(String rawInput) {
        skillTextValidator.validate(rawInput);

        String trimmed = rawInput.trim().replaceAll("\\s+", " ");
        String normalized = normalize(trimmed);
        if (normalized.isEmpty()) {
            throw new BusinessRuleException("Nome de competência inválido.");
        }

        // 1. Match exato em skills.normalized_name
        Optional<Skill> exactCanonical = skillRepository.findByNormalizedName(normalized);
        if (exactCanonical.isPresent()) {
            return new ResolutionResult(exactCanonical.get(), null, false, "EXACT_CANONICAL");
        }

        // 2. Match exato em skill_aliases.normalized_alias
        Optional<SkillAlias> exactAlias = skillAliasRepository.findByNormalizedAlias(normalized);
        if (exactAlias.isPresent()) {
            SkillAlias alias = exactAlias.get();
            return new ResolutionResult(alias.getSkill(), alias.getAliasName(), false, "EXACT_ALIAS");
        }

        List<Skill> allSkills = skillRepository.findAll();
        List<SkillAlias> allAliases = skillAliasRepository.findAll();

        // 3. Match compacto (ex: "React.js" <-> "ReactJS", "SpringBoot" <-> "Spring Boot")
        String compactInput = compact(normalized);
        if (compactInput.length() >= 3) {
            for (Skill skill : allSkills) {
                if (compact(skill.getNormalizedName()).equals(compactInput)) {
                    return new ResolutionResult(skill, null, false, "EXACT_CANONICAL");
                }
            }
            for (SkillAlias alias : allAliases) {
                if (compact(alias.getNormalizedAlias()).equals(compactInput)) {
                    return new ResolutionResult(alias.getSkill(), alias.getAliasName(), false, "EXACT_ALIAS");
                }
            }
        }

        // 4. Match por similaridade (Jaro-Winkler >= limiar configurável) com guarda contra falsos positivos
        if (normalized.length() >= 4) {
            FuzzyHit bestHit = findBestFuzzyMatch(normalized, allSkills, allAliases);
            if (bestHit != null) {
                if (skillAliasRepository.findByNormalizedAlias(normalized).isEmpty()
                        && skillRepository.findByNormalizedName(normalized).isEmpty()) {
                    SkillAlias autoAlias = SkillAlias.builder()
                            .skill(bestHit.skill())
                            .aliasName(truncate(trimmed, 100))
                            .normalizedAlias(normalized)
                            .build();
                    skillAliasRepository.save(autoAlias);
                }
                return new ResolutionResult(bestHit.skill(), truncate(trimmed, 100), false, "FUZZY_MATCH");
            }
        }

        // 5. Competência genuinamente nova (guarda contra colisão case-insensitive em canonical_name)
        String formattedCanonical = formatCanonicalName(trimmed);
        if (formattedCanonical.isBlank()) {
            formattedCanonical = truncate(trimmed, 100);
        }
        Optional<Skill> existingCanonical = skillRepository.findByCanonicalNameIgnoreCase(formattedCanonical);
        if (existingCanonical.isPresent()) {
            return new ResolutionResult(existingCanonical.get(), null, false, "EXACT_CANONICAL");
        }

        Skill newSkill = Skill.builder()
                .canonicalName(formattedCanonical)
                .normalizedName(normalized)
                .category(SkillCategory.GENERAL)
                .usageCount(0L)
                .createdByUser(true)
                .build();
        Skill saved = skillRepository.saveAndFlush(newSkill);
        log.info("Nova competência criada automaticamente: '{}' (normalizada: '{}')",
                saved.getCanonicalName(), saved.getNormalizedName());
        return new ResolutionResult(saved, null, true, "CREATED_NEW");
    }

    @Transactional
    public List<SkillResolveItemResponse> resolveSkills(List<String> rawInputs) {
        if (rawInputs == null || rawInputs.isEmpty()) {
            return List.of();
        }
        Map<Long, SkillResolveItemResponse> deduplicated = new LinkedHashMap<>();
        for (String input : rawInputs) {
            ResolutionResult res = resolveOrCreateSkillDetailed(input);
            Skill skill = res.skill();
            deduplicated.putIfAbsent(skill.getId(), new SkillResolveItemResponse(
                    input,
                    skill.getId(),
                    skill.getCanonicalName(),
                    skill.getCategory(),
                    res.matchedAlias(),
                    res.createdNew(),
                    res.resolutionType()
            ));
        }
        return new ArrayList<>(deduplicated.values());
    }

    @Transactional
    public void incrementUsage(Skill skill) {
        if (skill == null || skill.getId() == null) {
            return;
        }
        long current = skill.getUsageCount() != null ? skill.getUsageCount() : 0L;
        skill.setUsageCount(current + 1L);
        skillRepository.save(skill);
    }

    @Transactional(readOnly = true)
    public List<SkillSearchItemResponse> searchSkills(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(30, limit));
        String normQ = normalize(query);
        if (normQ.isEmpty()) {
            return skillRepository.findAllByOrderByUsageCountDescCanonicalNameAsc().stream()
                    .limit(safeLimit)
                    .map(s -> new SkillSearchItemResponse(
                            s.getId(),
                            s.getCanonicalName(),
                            s.getCategory(),
                            s.getUsageCount() != null ? s.getUsageCount() : 0L,
                            null,
                            "POPULAR"
                    ))
                    .toList();
        }

        String compactQ = compact(normQ);
        Map<Long, SearchCandidate> bestBySkillId = new LinkedHashMap<>();

        for (Skill skill : skillRepository.findAll()) {
            int priority = scoreMatch(normQ, compactQ, skill.getNormalizedName(), true);
            if (priority > 0) {
                registerSearchCandidate(bestBySkillId, skill, null, priority,
                        priority == 100 ? "CANONICAL_EXACT" : (priority >= 85 ? "CANONICAL_PREFIX" : "CANONICAL_MATCH"));
            }
        }

        for (SkillAlias alias : skillAliasRepository.findAll()) {
            int priority = scoreMatch(normQ, compactQ, alias.getNormalizedAlias(), false);
            if (priority > 0) {
                registerSearchCandidate(bestBySkillId, alias.getSkill(), alias.getAliasName(), priority,
                        priority >= 95 ? "ALIAS_EXACT" : (priority >= 80 ? "ALIAS_PREFIX" : "ALIAS_MATCH"));
            }
        }

        return bestBySkillId.values().stream()
                .sorted(Comparator
                        .comparingInt(SearchCandidate::priority).reversed()
                        .thenComparing(Comparator.comparingLong(SearchCandidate::usageCount).reversed())
                        .thenComparing(c -> c.skill().getCanonicalName(), String.CASE_INSENSITIVE_ORDER))
                .limit(safeLimit)
                .map(c -> new SkillSearchItemResponse(
                        c.skill().getId(),
                        c.skill().getCanonicalName(),
                        c.skill().getCategory(),
                        c.usageCount(),
                        c.matchedAlias(),
                        c.matchType()
                ))
                .toList();
    }

    private int scoreMatch(String normQ, String compactQ, String targetNorm, boolean canonical) {
        if (targetNorm == null || targetNorm.isEmpty()) {
            return 0;
        }
        String compactTarget = compact(targetNorm);
        if (targetNorm.equals(normQ) || (compactQ.length() >= 3 && compactTarget.equals(compactQ))) {
            return canonical ? 100 : 95;
        }
        if (targetNorm.startsWith(normQ) || (compactQ.length() >= 2 && compactTarget.startsWith(compactQ))) {
            return canonical ? 85 : 80;
        }
        if (targetNorm.contains(normQ) || (compactQ.length() >= 3 && compactTarget.contains(compactQ))) {
            return canonical ? 70 : 65;
        }
        if (normQ.length() >= 4 && targetNorm.length() >= 4 && isWithinLengthGuard(normQ, targetNorm)) {
            Double score = JARO_WINKLER.apply(normQ, targetNorm);
            if (score != null && score >= similarityThreshold) {
                return (int) Math.round(50 + score * 10);
            }
        }
        return 0;
    }

    private void registerSearchCandidate(
            Map<Long, SearchCandidate> map,
            Skill skill,
            String matchedAlias,
            int priority,
            String matchType
    ) {
        long usage = skill.getUsageCount() != null ? skill.getUsageCount() : 0L;
        SearchCandidate existing = map.get(skill.getId());
        if (existing == null || priority > existing.priority()) {
            map.put(skill.getId(), new SearchCandidate(skill, matchedAlias, priority, usage, matchType));
        }
    }

    private FuzzyHit findBestFuzzyMatch(String normalizedInput, List<Skill> skills, List<SkillAlias> aliases) {
        FuzzyHit best = null;
        for (Skill skill : skills) {
            double score = computeSafeSimilarity(normalizedInput, skill.getNormalizedName());
            if (score >= similarityThreshold && (best == null || score > best.score())) {
                best = new FuzzyHit(skill, score);
            }
        }
        for (SkillAlias alias : aliases) {
            double score = computeSafeSimilarity(normalizedInput, alias.getNormalizedAlias());
            if (score >= similarityThreshold && (best == null || score > best.score())) {
                best = new FuzzyHit(alias.getSkill(), score);
            }
        }
        return best;
    }

    private double computeSafeSimilarity(String input, String target) {
        if (target == null || target.length() < 4 || !isWithinLengthGuard(input, target)) {
            return 0.0;
        }
        double jw = JARO_WINKLER.apply(input, target);
        if (jw < similarityThreshold) {
            return 0.0;
        }
        int maxLen = Math.max(input.length(), target.length());
        int dist = LEVENSHTEIN.apply(input, target);
        double levRatio = 1.0 - ((double) dist / maxLen);
        return levRatio >= 0.72 ? jw : 0.0;
    }

    private static boolean isWithinLengthGuard(String a, String b) {
        int maxLen = Math.max(a.length(), b.length());
        int maxAllowedDiff = Math.max(2, (int) Math.floor(maxLen * 0.30));
        return Math.abs(a.length() - b.length()) <= maxAllowedDiff;
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    private record FuzzyHit(Skill skill, double score) {}

    private record SearchCandidate(
            Skill skill,
            String matchedAlias,
            int priority,
            long usageCount,
            String matchType
    ) {}
}
