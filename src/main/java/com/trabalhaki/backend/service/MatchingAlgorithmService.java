package com.trabalhaki.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trabalhaki.backend.domain.enums.SkillCategory;
import com.trabalhaki.backend.domain.enums.SkillType;
import com.trabalhaki.backend.domain.enums.WorkModality;
import com.trabalhaki.backend.domain.model.CandidateCertificate;
import com.trabalhaki.backend.domain.model.CandidateProfile;
import com.trabalhaki.backend.domain.model.CandidateSkill;
import com.trabalhaki.backend.domain.model.Job;
import com.trabalhaki.backend.domain.model.JobSkill;
import com.trabalhaki.backend.domain.model.Skill;
import com.trabalhaki.backend.domain.model.SkillAlias;
import com.trabalhaki.backend.dto.match.CompatibilityResult;
import com.trabalhaki.backend.repository.SkillAliasRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class MatchingAlgorithmService {

    // Weight configuration (Total: 100 points)
    private static final double REQUIRED_SKILLS_WEIGHT = 35.0;
    private static final double PREFERRED_SKILLS_WEIGHT = 15.0;
    private static final double EXPERIENCE_WEIGHT = 20.0;
    private static final double SALARY_WEIGHT = 15.0;
    private static final double MODALITY_LOCATION_WEIGHT = 15.0;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SkillNormalizationService skillNormalizationService;
    private final SkillAliasRepository skillAliasRepository;

    public MatchingAlgorithmService() {
        this(null, null);
    }

    @Autowired
    public MatchingAlgorithmService(
            SkillNormalizationService skillNormalizationService,
            SkillAliasRepository skillAliasRepository
    ) {
        this.skillNormalizationService = skillNormalizationService;
        this.skillAliasRepository = skillAliasRepository;
    }

    public CompatibilityResult calculateCompatibility(Job job, CandidateProfile candidate) {
        Map<String, String> explanation = new LinkedHashMap<>();

        double skillsScore = evaluateSkills(job, candidate, explanation);
        double experienceScore = evaluateExperience(job, candidate, explanation);
        double salaryScore = evaluateSalary(job, candidate, explanation);
        double modalityLocationScore = evaluateModalityAndLocation(job, candidate, explanation);
        int priorityBonus = calculatePriorityBonus(job, candidate, explanation);

        double totalScore = skillsScore + experienceScore + salaryScore + modalityLocationScore + priorityBonus;
        int normalizedScore = (int) Math.round(Math.max(0, Math.min(100, totalScore)));

        String jsonExplanation = "{}";
        try {
            jsonExplanation = objectMapper.writeValueAsString(explanation);
        } catch (Exception e) {
            log.error("Erro ao serializar explicação de compatibilidade: {}", e.getMessage());
        }

        return new CompatibilityResult(normalizedScore, explanation, jsonExplanation);
    }

    public int calculatePriorityBonus(Job job, CandidateProfile candidate, Map<String, String> explanation) {
        List<CandidateCertificate> certificates = candidate.getCertificates();
        if (certificates == null || certificates.isEmpty()) {
            return 0;
        }

        Set<Long> jobSkillIds = new HashSet<>();
        Set<String> jobSkillNames = new HashSet<>();
        if (job.getSkills() != null) {
            for (JobSkill js : job.getSkills()) {
                if (js.getSkill() == null) continue;
                if (js.getSkill().getId() != null) {
                    jobSkillIds.add(js.getSkill().getId());
                }
                jobSkillNames.add(normalizeSkillText(js.getSkill().getCanonicalName()));
            }
        }

        int totalBonus = 0;
        Set<String> matchedSkillsForExplanation = new LinkedHashSet<>();

        for (CandidateCertificate cert : certificates) {
            int certBonus = cert.getPriorityBonus() != null ? cert.getPriorityBonus() : 0;
            if (certBonus <= 0) {
                continue;
            }
            List<String> certSkills = cert.getVerifiedSkillsList();
            List<String> matched = certSkills.stream()
                    .filter(s -> matchesJobSkill(s, jobSkillIds, jobSkillNames))
                    .toList();

            if (!matched.isEmpty()) {
                totalBonus += certBonus;
                matchedSkillsForExplanation.addAll(matched);
            } else {
                totalBonus += Math.min(2, Math.max(1, certBonus / 2));
                matchedSkillsForExplanation.addAll(certSkills);
            }
        }

        int cappedBonus = Math.min(12, totalBonus);
        if (cappedBonus > 0 && explanation != null) {
            String skillsSummary = matchedSkillsForExplanation.isEmpty()
                    ? "certificado verificado"
                    : String.join(", ", matchedSkillsForExplanation);
            explanation.put(
                    "certificates",
                    String.format(
                            "Competências verificadas por certificado (%s): +%d pts de prioridade na fila",
                            skillsSummary,
                            cappedBonus
                    )
            );
        }
        return cappedBonus;
    }

    private boolean matchesJobSkill(String rawSkillName, Set<Long> jobSkillIds, Set<String> jobSkillNames) {
        String norm = normalizeSkillText(rawSkillName);
        if (jobSkillNames.contains(norm)) {
            return true;
        }
        if (skillAliasRepository != null) {
            Optional<SkillAlias> aliasOpt = skillAliasRepository.findByNormalizedAlias(norm);
            if (aliasOpt.isPresent() && aliasOpt.get().getSkill() != null) {
                Skill canonical = aliasOpt.get().getSkill();
                if (canonical.getId() != null && jobSkillIds.contains(canonical.getId())) {
                    return true;
                }
                return jobSkillNames.contains(normalizeSkillText(canonical.getCanonicalName()));
            }
        }
        return false;
    }

    private String normalizeSkillText(String raw) {
        if (raw == null) return "";
        if (skillNormalizationService != null) {
            return skillNormalizationService.normalize(raw);
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private double evaluateSkills(Job job, CandidateProfile candidate, Map<String, String> explanation) {
        Set<Long> candidateSkillIds = new HashSet<>();
        Set<String> candidateSkillNorms = new HashSet<>();
        Set<SkillCategory> candidateCategories = new HashSet<>();

        if (candidate.getSkills() != null) {
            for (CandidateSkill cs : candidate.getSkills()) {
                Skill s = cs.getSkill();
                if (s == null) continue;
                if (s.getId() != null) {
                    candidateSkillIds.add(s.getId());
                }
                if (s.getCanonicalName() != null) {
                    candidateSkillNorms.add(normalizeSkillText(s.getCanonicalName()));
                }
                if (s.getCategory() != null && s.getCategory() != SkillCategory.GENERAL) {
                    candidateCategories.add(s.getCategory());
                }
            }
        }

        List<JobSkill> jobSkills = job.getSkills() == null ? List.of() : job.getSkills();

        List<JobSkill> requiredSkills = jobSkills.stream()
                .filter(js -> js.getType() == SkillType.REQUIRED && js.getSkill() != null)
                .toList();

        List<JobSkill> preferredSkills = jobSkills.stream()
                .filter(js -> js.getType() == SkillType.PREFERRED && js.getSkill() != null)
                .toList();

        SkillGroupEval requiredEval = evaluateSkillGroup(
                requiredSkills, REQUIRED_SKILLS_WEIGHT, candidateSkillIds, candidateSkillNorms, candidateCategories);
        SkillGroupEval preferredEval = evaluateSkillGroup(
                preferredSkills, PREFERRED_SKILLS_WEIGHT, candidateSkillIds, candidateSkillNorms, candidateCategories);

        StringBuilder skillMsg = new StringBuilder(String.format(
                "Habilidades: atende %d de %d obrigatórias e %d de %d diferenciais",
                requiredEval.exactMatches(), requiredSkills.size(),
                preferredEval.exactMatches(), preferredSkills.size()
        ));
        int totalPartial = requiredEval.partialCategoryMatches() + preferredEval.partialCategoryMatches();
        if (totalPartial > 0) {
            skillMsg.append(String.format(
                    " (+%d parcial(is) por categoria relacionada — 50%% do peso)",
                    totalPartial
            ));
        }
        explanation.put("skills", skillMsg.toString());

        return requiredEval.score() + preferredEval.score();
    }

    private SkillGroupEval evaluateSkillGroup(
            List<JobSkill> groupSkills,
            double maxWeight,
            Set<Long> candidateSkillIds,
            Set<String> candidateSkillNorms,
            Set<SkillCategory> candidateCategories
    ) {
        if (groupSkills.isEmpty()) {
            return new SkillGroupEval(maxWeight, 0, 0);
        }
        int exactMatches = 0;
        int partialMatches = 0;
        double weightedUnits = 0.0;

        for (JobSkill js : groupSkills) {
            Skill skill = js.getSkill();
            boolean exact = (skill.getId() != null && candidateSkillIds.contains(skill.getId()))
                    || (skill.getCanonicalName() != null
                    && candidateSkillNorms.contains(normalizeSkillText(skill.getCanonicalName())));
            if (exact) {
                exactMatches++;
                weightedUnits += 1.0;
            } else if (skill.getCategory() != null
                    && skill.getCategory() != SkillCategory.GENERAL
                    && candidateCategories.contains(skill.getCategory())) {
                partialMatches++;
                weightedUnits += 0.5;
            }
        }
        double score = (weightedUnits / groupSkills.size()) * maxWeight;
        return new SkillGroupEval(score, exactMatches, partialMatches);
    }

    private record SkillGroupEval(double score, int exactMatches, int partialCategoryMatches) {}

    private double evaluateExperience(Job job, CandidateProfile candidate, Map<String, String> explanation) {
        int reqExp = job.getExperienceYears() != null ? job.getExperienceYears() : 0;
        int candExp = candidate.getExperienceYears() != null ? candidate.getExperienceYears() : 0;

        if (reqExp == 0) {
            explanation.put("experience", "Experiência compatível (sem requisito mínimo de anos exigido)");
            return EXPERIENCE_WEIGHT;
        }

        if (candExp >= reqExp) {
            explanation.put("experience", String.format("Experiência atende integralmente ao requisito (%d anos vs %d anos exigidos)", candExp, reqExp));
            return EXPERIENCE_WEIGHT;
        }

        // Proportional partial score for candidate with less experience (rule: never hard-block)
        double ratio = (double) candExp / reqExp;
        double score = ratio * EXPERIENCE_WEIGHT;
        explanation.put("experience", String.format("Experiência de %d ano(s) para requisito de %d ano(s) (compatibilidade parcial)", candExp, reqExp));
        return score;
    }

    private double evaluateSalary(Job job, CandidateProfile candidate, Map<String, String> explanation) {
        BigDecimal candSalary = candidate.getMinimumSalaryExpectation();
        BigDecimal jobMin = job.getMinimumSalary();
        BigDecimal jobMax = job.getMaximumSalary();

        if (candSalary == null || candSalary.compareTo(BigDecimal.ZERO) <= 0) {
            explanation.put("salary", "Faixa salarial dentro das preferências gerais");
            return SALARY_WEIGHT;
        }

        // Scope overlap: if candidate minimum expectation is within or below the job offer range
        if (candSalary.compareTo(jobMax) <= 0) {
            explanation.put("salary", String.format("Pretensão salarial de R$ %.2f está dentro ou abaixo da faixa da vaga (R$ %.2f - R$ %.2f)",
                    candSalary, jobMin, jobMax));
            return SALARY_WEIGHT;
        }

        // Partial score if slightly above maximum budget (never hard block)
        double differenceRatio = candSalary.subtract(jobMax).doubleValue() / jobMax.doubleValue();
        if (differenceRatio <= 0.25) {
            explanation.put("salary", String.format("Pretensão de R$ %.2f ligeiramente acima da faixa máxima de R$ %.2f (compatibilidade moderada)",
                    candSalary, jobMax));
            return SALARY_WEIGHT * 0.6;
        } else if (differenceRatio <= 0.50) {
            explanation.put("salary", String.format("Pretensão de R$ %.2f acima da faixa máxima de R$ %.2f", candSalary, jobMax));
            return SALARY_WEIGHT * 0.3;
        }

        explanation.put("salary", String.format("Pretensão de R$ %.2f consideravelmente acima da faixa máxima de R$ %.2f", candSalary, jobMax));
        return SALARY_WEIGHT * 0.1;
    }

    private double evaluateModalityAndLocation(Job job, CandidateProfile candidate, Map<String, String> explanation) {
        // REMOTE: Rule 11 & 31: Location must NOT negatively influence score for remote jobs
        if (job.getModality() == WorkModality.REMOTE) {
            explanation.put("modality", "Modalidade Remota: compatibilidade geográfica total");
            explanation.put("location", "Sem restrição geográfica aplicável");
            return MODALITY_LOCATION_WEIGHT;
        }

        // HYBRID or ONSITE: Location is relevant
        double modalityPoints = (job.getModality() == candidate.getPreferredModality()) ?
                MODALITY_LOCATION_WEIGHT * 0.5 : MODALITY_LOCATION_WEIGHT * 0.25;

        double locationPoints = 0.0;
        boolean sameCity = job.getCity() != null && candidate.getCity() != null &&
                job.getCity().equalsIgnoreCase(candidate.getCity().trim());
        boolean sameState = job.getState() != null && candidate.getState() != null &&
                job.getState().equalsIgnoreCase(candidate.getState().trim());

        if (sameCity) {
            locationPoints = MODALITY_LOCATION_WEIGHT * 0.5;
            explanation.put("location", String.format("Mesma cidade (%s, %s)", job.getCity(), job.getState()));
        } else if (sameState) {
            locationPoints = MODALITY_LOCATION_WEIGHT * 0.25;
            explanation.put("location", String.format("Mesmo estado (%s)", job.getState()));
        } else {
            locationPoints = MODALITY_LOCATION_WEIGHT * 0.1;
            explanation.put("location", "Localização em outro estado/região");
        }

        explanation.put("modality", String.format("Modalidade da vaga: %s (preferência do candidato: %s)",
                job.getModality(), candidate.getPreferredModality() != null ? candidate.getPreferredModality() : "Não especificada"));

        return modalityPoints + locationPoints;
    }
}
