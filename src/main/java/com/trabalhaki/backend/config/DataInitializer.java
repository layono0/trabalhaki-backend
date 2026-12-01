package com.trabalhaki.backend.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trabalhaki.backend.domain.enums.*;
import com.trabalhaki.backend.domain.model.*;
import com.trabalhaki.backend.repository.*;
import com.trabalhaki.backend.service.SkillNormalizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.*;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final CandidateProfileRepository candidateProfileRepository;
    private final CompanyRepository companyRepository;
    private final SkillRepository skillRepository;
    private final SkillAliasRepository skillAliasRepository;
    private final SkillNormalizationService skillNormalizationService;
    private final JobRepository jobRepository;
    private final CandidateLikeRepository candidateLikeRepository;
    private final CompanyLikeRepository companyLikeRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${trabalhaki.seed.demo-data:false}")
    private boolean seedDemoData;

    @Override
    public void run(String... args) {
        seedSkills();

        // Garante que a conta de teste Tech Corp Brasil possua privilégio PREMIUM
        companyRepository.findByCnpj("33000167000101").ifPresent(company -> {
            if (company.getPlanType() != PlanType.PREMIUM) {
                company.setPlanType(PlanType.PREMIUM);
                companyRepository.save(company);
                log.info("Plano da empresa '{}' atualizado para PREMIUM.", company.getName());
            }
        });

        if (!seedDemoData) {
            return;
        }

        Company savedCompany = null;
        boolean freshCompanySeed = !userRepository.existsByEmail("empresa@trabalhaki.com");
        if (freshCompanySeed) {
            Company company = Company.builder()
                    .name("Tech Corp Brasil")
                    .cnpj("33000167000101")
                    .description("Empresa de tecnologia focada em inovação e produtos digitais.")
                    .industry("Tecnologia da Informação")
                    .companySize("50-200")
                    .city("São Paulo")
                    .state("SP")
                    .country("Brasil")
                    .latitude(-23.5505)
                    .longitude(-46.6333)
                    .verificationStatus(VerificationStatus.VERIFIED)
                    .planType(PlanType.PREMIUM)
                    .active(true)
                    .build();
            savedCompany = companyRepository.save(company);

            User companyAdmin = User.builder()
                    .email("empresa@trabalhaki.com")
                    .password(passwordEncoder.encode("123456"))
                    .role(Role.COMPANY)
                    .companyRole(CompanyRole.ADMIN)
                    .companyId(savedCompany.getId())
                    .active(true)
                    .build();
            userRepository.save(companyAdmin);
            log.info("Mock company and admin account seeded: empresa@trabalhaki.com");
        } else {
            savedCompany = companyRepository.findByCnpj("33000167000101").orElse(null);
        }

        CandidateProfile savedProfile = null;
        if (!userRepository.existsByEmail("candidato@trabalhaki.com")) {
            User candidate = User.builder()
                    .email("candidato@trabalhaki.com")
                    .password(passwordEncoder.encode("123456"))
                    .role(Role.CANDIDATE)
                    .active(true)
                    .build();
            User savedCandidate = userRepository.save(candidate);

            CandidateProfile profile = CandidateProfile.builder()
                    .user(savedCandidate)
                    .name("João Silva")
                    .desiredRole("Desenvolvedor Backend")
                    .area("Tecnologia")
                    .experienceYears(3)
                    .city("São Paulo")
                    .state("SP")
                    .country("Brasil")
                    .latitude(-23.5505)
                    .longitude(-46.6333)
                    .minimumSalaryExpectation(BigDecimal.valueOf(4000.00))
                    .preferredModality(WorkModality.REMOTE)
                    .preferredContractType("CLT / PJ")
                    .completionPercentage(85)
                    .build();
            savedProfile = candidateProfileRepository.save(profile);
            log.info("Mock candidate account and profile seeded: candidato@trabalhaki.com");
        } else {
            savedProfile = candidateProfileRepository.findAll().stream().findFirst().orElse(null);
        }

        // Link candidate skills if empty
        if (savedProfile != null && (savedProfile.getSkills() == null || savedProfile.getSkills().isEmpty())) {
            List<String> skillsToLink = List.of("Java", "Spring Boot", "SQL", "Docker", "Git", "REST API", "Flutter");
            attachCandidateSkills(savedProfile, skillsToLink);
            candidateProfileRepository.save(savedProfile);
            log.info("Candidate skills linked for João Silva: {}", skillsToLink);
        }

        // Seed demo jobs only on initial database seed (never resurrect deleted jobs or attach demo applicants to CLOSED jobs)
        Job job1 = null;
        Job job2 = null;
        if (savedCompany != null) {
            List<Job> existingCompanyJobs = jobRepository.findByCompany(savedCompany);
            boolean demoApplicantsAlreadySeeded = userRepository.existsByEmail("ana.costa@trabalhaki.com");
            if (existingCompanyJobs.isEmpty() && (freshCompanySeed || !demoApplicantsAlreadySeeded)) {
                job1 = Job.builder()
                        .company(savedCompany)
                        .title("Desenvolvedor Java Backend Pleno")
                        .description("Venha fazer parte do nosso time de engenharia backend desenvolvendo microsserviços escaláveis com Spring Boot e Docker.")
                        .minimumSalary(BigDecimal.valueOf(5000.00))
                        .maximumSalary(BigDecimal.valueOf(7500.00))
                        .modality(WorkModality.REMOTE)
                        .city("São Paulo")
                        .state("SP")
                        .country("Brasil")
                        .contractType("CLT")
                        .seniorityLevel("Pleno")
                        .experienceYears(2)
                        .status(JobStatus.ACTIVE)
                        .benefits(List.of("Vale Refeição R$ 1.200/mês", "Plano de Saúde Bradesco Top", "Auxílio Home Office R$ 350", "Gympass"))
                        .build();
                job1 = jobRepository.save(job1);
                attachJobSkills(job1, List.of("Java", "Spring Boot", "SQL"), List.of("Docker", "AWS"));

                job2 = Job.builder()
                        .company(savedCompany)
                        .title("Pessoa Desenvolvedora Full Stack React & Java")
                        .description("Atue na evolução da plataforma web e APIs de alta disponibilidade em squads multidisciplinares 100% remotas.")
                        .minimumSalary(BigDecimal.valueOf(5500.00))
                        .maximumSalary(BigDecimal.valueOf(8500.00))
                        .modality(WorkModality.REMOTE)
                        .city("São Paulo")
                        .state("SP")
                        .country("Brasil")
                        .contractType("CLT")
                        .seniorityLevel("Pleno")
                        .experienceYears(3)
                        .status(JobStatus.ACTIVE)
                        .benefits(List.of("Vale Refeição R$ 1.200/mês", "Plano de Saúde Nacional", "Auxílio Educação", "Horário Flexível"))
                        .build();
                job2 = jobRepository.save(job2);
                attachJobSkills(job2, List.of("React", "TypeScript", "Java"), List.of("REST API", "Docker"));

                log.info("2 Demo jobs created for company: {}", savedCompany.getName());

                // Pre-seed company interest on João Silva for job1 to enable instant match demonstration in mobile app
                if (savedProfile != null && !companyLikeRepository.existsByCompanyAndJobAndCandidate(savedCompany, job1, savedProfile)) {
                    CompanyLike companyLike = CompanyLike.builder()
                            .company(savedCompany)
                            .job(job1)
                            .candidate(savedProfile)
                            .build();
                    companyLikeRepository.save(companyLike);
                    log.info("Company like pre-registered for candidate {} on job '{}'", savedProfile.getName(), job1.getTitle());
                }
            } else {
                List<Job> activeCompanyJobs = existingCompanyJobs.stream()
                        .filter(j -> j.getStatus() == JobStatus.ACTIVE)
                        .toList();
                if (!activeCompanyJobs.isEmpty()) {
                    job1 = activeCompanyJobs.get(0);
                    if (activeCompanyJobs.size() > 1) {
                        job2 = activeCompanyJobs.get(1);
                    }
                }
            }
        }

        // Seed additional demo candidates who already applied to the demo jobs (visible in Employer Swipe)
        if (job1 != null) {
            seedDemoApplicant(
                    "ana.costa@trabalhaki.com",
                    "Ana Clara Costa",
                    "Engenheira de Software Backend",
                    "Tecnologia",
                    4,
                    "Engenharia de Software",
                    "Belo Horizonte",
                    "MG",
                    BigDecimal.valueOf(6200.00),
                    WorkModality.REMOTE,
                    "CLT",
                    95,
                    List.of("Java", "Spring Boot", "SQL", "Docker", "AWS", "Microservices"),
                    job2 != null ? List.of(job1, job2) : List.of(job1)
            );
            seedDemoApplicant(
                    "lucas.mendes@trabalhaki.com",
                    "Lucas Henrique Mendes",
                    "Desenvolvedor Full Stack",
                    "Tecnologia",
                    3,
                    "Sistemas de Informação",
                    "Curitiba",
                    "PR",
                    BigDecimal.valueOf(5800.00),
                    WorkModality.REMOTE,
                    "CLT / PJ",
                    90,
                    List.of("React", "TypeScript", "Node.js", "Java", "REST API", "PostgreSQL"),
                    job2 != null ? List.of(job1, job2) : List.of(job1)
            );
            seedDemoApplicant(
                    "mariana.rocha@trabalhaki.com",
                    "Mariana Rocha",
                    "Desenvolvedora Java Júnior",
                    "Tecnologia",
                    1,
                    "Análise e Desenvolvimento de Sistemas",
                    "Campinas",
                    "SP",
                    BigDecimal.valueOf(4200.00),
                    WorkModality.HYBRID,
                    "CLT",
                    80,
                    List.of("Java", "SQL", "Git", "REST API"),
                    List.of(job1)
            );
            seedDemoApplicant(
                    "pedro.almeida@trabalhaki.com",
                    "Pedro Almeida",
                    "Desenvolvedor Front-end React",
                    "Tecnologia",
                    3,
                    "Ciência da Computação",
                    "Florianópolis",
                    "SC",
                    BigDecimal.valueOf(6500.00),
                    WorkModality.REMOTE,
                    "PJ",
                    85,
                    List.of("React", "TypeScript", "Git", "Docker", "REST API"),
                    job2 != null ? List.of(job2) : List.of(job1)
            );
        }
    }

    private void seedDemoApplicant(
            String email,
            String name,
            String desiredRole,
            String area,
            int experienceYears,
            String education,
            String city,
            String state,
            BigDecimal minimumSalaryExpectation,
            WorkModality preferredModality,
            String preferredContractType,
            int completionPercentage,
            List<String> skillNames,
            List<Job> appliedJobs
    ) {
        if (userRepository.existsByEmail(email)) {
            return;
        }
        User user = userRepository.save(User.builder()
                .email(email)
                .password(passwordEncoder.encode("123456"))
                .role(Role.CANDIDATE)
                .active(true)
                .build());

        CandidateProfile profile = candidateProfileRepository.save(CandidateProfile.builder()
                .user(user)
                .name(name)
                .desiredRole(desiredRole)
                .area(area)
                .experienceYears(experienceYears)
                .education(education)
                .city(city)
                .state(state)
                .country("Brasil")
                .minimumSalaryExpectation(minimumSalaryExpectation)
                .preferredModality(preferredModality)
                .preferredContractType(preferredContractType)
                .completionPercentage(completionPercentage)
                .build());

        attachCandidateSkills(profile, skillNames);
        CandidateProfile savedProfile = candidateProfileRepository.save(profile);

        for (Job job : appliedJobs) {
            if (job == null || job.getStatus() != JobStatus.ACTIVE) {
                continue;
            }
            if (!candidateLikeRepository.existsByCandidateAndJob(savedProfile, job)) {
                candidateLikeRepository.save(CandidateLike.builder()
                        .candidate(savedProfile)
                        .job(job)
                        .build());
            }
        }
    }

    private void attachCandidateSkills(CandidateProfile profile, List<String> skillNames) {
        if (skillNames == null) return;
        Map<Long, CandidateSkill> uniqueBySkillId = new LinkedHashMap<>();
        for (String skillName : skillNames) {
            if (skillName == null || skillName.isBlank()) continue;
            Skill skill = skillNormalizationService.resolveOrCreateSkill(skillName);
            if (!uniqueBySkillId.containsKey(skill.getId())) {
                uniqueBySkillId.put(skill.getId(), CandidateSkill.builder()
                        .candidate(profile)
                        .skill(skill)
                        .build());
                skillNormalizationService.incrementUsage(skill);
            }
        }
        profile.getSkills().addAll(uniqueBySkillId.values());
    }

    private void attachJobSkills(Job job, List<String> required, List<String> preferred) {
        Map<Long, JobSkill> uniqueBySkillId = new LinkedHashMap<>();
        for (String sName : required) {
            if (sName == null || sName.isBlank()) continue;
            Skill skill = skillNormalizationService.resolveOrCreateSkill(sName);
            if (!uniqueBySkillId.containsKey(skill.getId())) {
                uniqueBySkillId.put(skill.getId(), JobSkill.builder()
                        .job(job)
                        .skill(skill)
                        .type(SkillType.REQUIRED)
                        .build());
                skillNormalizationService.incrementUsage(skill);
            }
        }
        for (String sName : preferred) {
            if (sName == null || sName.isBlank()) continue;
            Skill skill = skillNormalizationService.resolveOrCreateSkill(sName);
            if (!uniqueBySkillId.containsKey(skill.getId())) {
                uniqueBySkillId.put(skill.getId(), JobSkill.builder()
                        .job(job)
                        .skill(skill)
                        .type(SkillType.PREFERRED)
                        .build());
                skillNormalizationService.incrementUsage(skill);
            }
        }
        job.getSkills().addAll(uniqueBySkillId.values());
        jobRepository.save(job);
    }

    private record SeedSkillEntry(String canonicalName, String category, List<String> aliases) {}

    private void seedSkills() {
        ObjectMapper mapper = new ObjectMapper();
        int seededSkills = 0;
        int seededAliases = 0;

        try (InputStream is = new ClassPathResource("skills/skills-catalog.json").getInputStream()) {
            List<SeedSkillEntry> entries = mapper.readValue(is, new TypeReference<>() {});
            for (SeedSkillEntry entry : entries) {
                if (entry.canonicalName() == null || entry.canonicalName().isBlank()) continue;
                String canonical = entry.canonicalName().trim();
                String normalized = skillNormalizationService.normalize(canonical);
                SkillCategory category = SkillCategory.fromStringOrDefault(entry.category());

                Skill skill = skillRepository.findByNormalizedName(normalized)
                        .orElseGet(() -> skillRepository.save(Skill.builder()
                                .canonicalName(canonical)
                                .normalizedName(normalized)
                                .category(category)
                                .usageCount(0L)
                                .createdByUser(false)
                                .build()));
                seededSkills++;

                if (entry.aliases() != null) {
                    for (String aliasRaw : entry.aliases()) {
                        if (aliasRaw == null || aliasRaw.isBlank()) continue;
                        String aliasClean = aliasRaw.trim();
                        String aliasNorm = skillNormalizationService.normalize(aliasClean);
                        if (aliasNorm.isEmpty() || aliasNorm.equals(normalized)) continue;

                        if (skillAliasRepository.findByNormalizedAlias(aliasNorm).isEmpty()
                                && skillRepository.findByNormalizedName(aliasNorm).isEmpty()) {
                            skillAliasRepository.save(SkillAlias.builder()
                                    .skill(skill)
                                    .aliasName(aliasClean)
                                    .normalizedAlias(aliasNorm)
                                    .build());
                            seededAliases++;
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("Falha ao carregar catálogo de competências: {}", e.getMessage(), e);
        }
        log.info("Skills catalog seeded ({} canonical skills, {} new aliases)", seededSkills, seededAliases);
    }
}
