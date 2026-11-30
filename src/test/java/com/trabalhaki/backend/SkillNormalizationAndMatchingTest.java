package com.trabalhaki.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trabalhaki.backend.domain.enums.SkillCategory;
import com.trabalhaki.backend.domain.enums.SkillType;
import com.trabalhaki.backend.domain.enums.WorkModality;
import com.trabalhaki.backend.domain.model.*;
import com.trabalhaki.backend.dto.auth.LoginRequest;
import com.trabalhaki.backend.dto.auth.LoginResponse;
import com.trabalhaki.backend.dto.candidate.UpdateCandidateProfileRequest;
import com.trabalhaki.backend.dto.job.CreateJobRequest;
import com.trabalhaki.backend.dto.job.JobSkillRequest;
import com.trabalhaki.backend.dto.skill.ResolveSkillsRequest;
import com.trabalhaki.backend.repository.SkillRepository;
import com.trabalhaki.backend.service.CandidateProfileService;
import com.trabalhaki.backend.service.JobService;
import com.trabalhaki.backend.service.MatchingAlgorithmService;
import com.trabalhaki.backend.service.SkillNormalizationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SkillNormalizationAndMatchingTest {

    @Autowired
    private SkillNormalizationService skillNormalizationService;

    @Autowired
    private SkillRepository skillRepository;

    @Autowired
    private JobService jobService;

    @Autowired
    private CandidateProfileService candidateProfileService;

    @Autowired
    private MatchingAlgorithmService matchingAlgorithmService;

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String loginAndGetToken(String email, String password) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readValue(response, LoginResponse.class).getAccessToken();
    }

    @Test
    void shouldNormalizeAccentsPunctuationAndPreservePlusAndSharp() {
        assertEquals("atendimento ao cliente", skillNormalizationService.normalize("  Atendimento ao Cliente!  "));
        assertEquals("c++", skillNormalizationService.normalize("C++"));
        assertEquals("c#", skillNormalizationService.normalize("C#"));
        assertEquals("react js", skillNormalizationService.normalize("React.js"));
        assertEquals("metodologias ageis", skillNormalizationService.normalize("Metodologias Ágeis"));
    }

    @Test
    void shouldResolveCatalogSynonymsToSameCanonicalSkill() {
        Skill js1 = skillNormalizationService.resolveOrCreateSkill("JS");
        Skill js2 = skillNormalizationService.resolveOrCreateSkill("ECMAScript");
        Skill js3 = skillNormalizationService.resolveOrCreateSkill("JavaScript");
        assertEquals("JavaScript", js1.getCanonicalName());
        assertEquals(js1.getId(), js2.getId());
        assertEquals(js1.getId(), js3.getId());

        Skill react1 = skillNormalizationService.resolveOrCreateSkill("ReactJS");
        Skill react2 = skillNormalizationService.resolveOrCreateSkill("React.js");
        Skill react3 = skillNormalizationService.resolveOrCreateSkill("React Native Web");
        assertEquals("React", react1.getCanonicalName());
        assertEquals(react1.getId(), react2.getId());
        assertEquals(react1.getId(), react3.getId());

        Skill sac = skillNormalizationService.resolveOrCreateSkill("SAC");
        Skill support = skillNormalizationService.resolveOrCreateSkill("Suporte ao Cliente");
        assertEquals("Atendimento ao Cliente", sac.getCanonicalName());
        assertEquals(sac.getId(), support.getId());

        Skill scrum = skillNormalizationService.resolveOrCreateSkill("Scrum");
        Skill kanban = skillNormalizationService.resolveOrCreateSkill("Gestão Ágil");
        assertEquals("Metodologias Ágeis", scrum.getCanonicalName());
        assertEquals(scrum.getId(), kanban.getId());

        Skill word = skillNormalizationService.resolveOrCreateSkill("Word");
        assertEquals("Pacote Office", word.getCanonicalName());
    }

    @Test
    void shouldResolveFuzzyTyposWithoutFalsePositives() {
        var typoJs = skillNormalizationService.resolveOrCreateSkillDetailed("Javascrpt");
        assertEquals("JavaScript", typoJs.skill().getCanonicalName());
        assertEquals("FUZZY_MATCH", typoJs.resolutionType());
        assertFalse(typoJs.createdNew());

        // Anti-false-positive: Java não pode virar JavaScript, C++ não pode virar C#, UI não pode virar UX
        Skill java = skillNormalizationService.resolveOrCreateSkill("Java");
        Skill js = skillNormalizationService.resolveOrCreateSkill("JavaScript");
        assertNotEquals(java.getId(), js.getId());

        Skill cpp = skillNormalizationService.resolveOrCreateSkill("C++");
        Skill csharp = skillNormalizationService.resolveOrCreateSkill("C#");
        assertEquals("C++", cpp.getCanonicalName());
        assertEquals("C# e .NET", csharp.getCanonicalName());
        assertNotEquals(cpp.getId(), csharp.getId());
    }

    @Test
    void shouldAutoCreateGenuinelyNewSkillAndMakeItSearchable() {
        var created = skillNormalizationService.resolveOrCreateSkillDetailed("GraphQL");
        assertTrue(created.createdNew());
        assertEquals("GraphQL", created.skill().getCanonicalName());
        assertEquals(SkillCategory.GENERAL, created.skill().getCategory());
        assertTrue(created.skill().getCreatedByUser());

        var searchHits = skillNormalizationService.searchSkills("graph", 5);
        assertTrue(searchHits.stream().anyMatch(h -> h.canonicalName().equals("GraphQL")));

        // Acronym preservation and Portuguese Title Case
        Skill erp = skillNormalizationService.resolveOrCreateSkill("ERP");
        assertEquals("ERP", erp.getCanonicalName());
        Skill customPt = skillNormalizationService.resolveOrCreateSkill("gestao de frotas");
        assertEquals("Gestao de Frotas", customPt.getCanonicalName());
    }

    @Test
    void shouldDeduplicateSynonymsOnJobAndCandidateProfile() {
        var createdJob = jobService.createJob("empresa@trabalhaki.com", new CreateJobRequest(
                "Pessoa Desenvolvedora Mobile & Web",
                "Vaga para testar deduplicação de sinônimos",
                new BigDecimal("5000.00"),
                new BigDecimal("7500.00"),
                WorkModality.REMOTE,
                null, null, "Brasil", null, null,
                "CLT", "Pleno", 2,
                List.of("VR"),
                List.of(
                        new JobSkillRequest("Dart", SkillType.PREFERRED),
                        new JobSkillRequest("Flutter", SkillType.REQUIRED),
                        new JobSkillRequest("ReactJS", SkillType.REQUIRED),
                        new JobSkillRequest("React.js", SkillType.PREFERRED)
                )
        ));

        assertEquals(2, createdJob.skills().size());
        assertTrue(createdJob.skills().stream()
                .anyMatch(s -> s.skillName().equals("Flutter") && s.skillType() == SkillType.REQUIRED));
        assertTrue(createdJob.skills().stream()
                .anyMatch(s -> s.skillName().equals("React") && s.skillType() == SkillType.REQUIRED));

        var updatedProfile = candidateProfileService.updateProfile("candidato@trabalhaki.com",
                new UpdateCandidateProfileRequest(
                        null, null, null, null, null, null, null, null, null, null, null, null,
                        List.of("JS", "ECMAScript", "SAC", "Suporte ao Cliente")
                ));
        assertEquals(2, updatedProfile.skills().size());
        assertTrue(updatedProfile.skills().containsAll(List.of("JavaScript", "Atendimento ao Cliente")));
    }

    @Test
    void shouldGiveFullMatchForSynonymsAndPartialMatchForSameCategoryInMatchingAlgorithm() {
        Skill react = skillRepository.findByNormalizedName("react").orElseThrow();
        Skill js = skillRepository.findByNormalizedName("javascript").orElseThrow();
        Skill python = skillRepository.findByNormalizedName("python").orElseThrow();

        // 1. Sinônimos unificados no mesmo skill.id garantem 100% dos 50 pts de skills
        Job jobWithReact = Job.builder()
                .minimumSalary(new BigDecimal("4000"))
                .maximumSalary(new BigDecimal("6000"))
                .modality(WorkModality.REMOTE)
                .experienceYears(1)
                .skills(List.of(
                        JobSkill.builder().skill(react).type(SkillType.REQUIRED).build(),
                        JobSkill.builder().skill(js).type(SkillType.PREFERRED).build()
                ))
                .build();

        CandidateProfile candidateExact = CandidateProfile.builder()
                .experienceYears(2)
                .minimumSalaryExpectation(new BigDecimal("4000"))
                .preferredModality(WorkModality.REMOTE)
                .skills(List.of(
                        CandidateSkill.builder().skill(react).build(),
                        CandidateSkill.builder().skill(js).build()
                ))
                .build();

        var exactResult = matchingAlgorithmService.calculateCompatibility(jobWithReact, candidateExact);
        assertEquals(100, exactResult.score());
        assertTrue(exactResult.explanation().get("skills").contains("1 de 1 obrigatórias e 1 de 1 diferenciais"));

        // 2. Candidato sem React/JS, mas com Python (mesma categoria TECH) recebe 50% do peso das skills
        CandidateProfile candidateSameCategory = CandidateProfile.builder()
                .experienceYears(2)
                .minimumSalaryExpectation(new BigDecimal("4000"))
                .preferredModality(WorkModality.REMOTE)
                .skills(List.of(
                        CandidateSkill.builder().skill(python).build()
                ))
                .build();

        var partialResult = matchingAlgorithmService.calculateCompatibility(jobWithReact, candidateSameCategory);
        // 50% de 50 pts (25) + 20 exp + 15 sal + 15 mod/loc = 75
        assertEquals(75, partialResult.score());
        assertTrue(partialResult.explanation().get("skills").contains("50% do peso"));
    }

    @Test
    void shouldExposeSearchAndResolveEndpointsViaRest() throws Exception {
        String companyToken = loginAndGetToken("empresa@trabalhaki.com", "123456");

        mockMvc.perform(get("/api/v1/skills/search")
                        .param("q", "JS")
                        .param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].canonicalName").value("JavaScript"))
                .andExpect(jsonPath("$[0].matchedAlias").value("JS"))
                .andExpect(jsonPath("$[0].category").value("TECH"));

        mockMvc.perform(post("/api/v1/skills/resolve")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResolveSkillsRequest(List.of("ReactJS", "SAC", "Kubernetes", "Observabilidade")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].canonicalName").value("React"))
                .andExpect(jsonPath("$[0].matchedAlias").value("ReactJS"))
                .andExpect(jsonPath("$[1].canonicalName").value("Atendimento ao Cliente"))
                .andExpect(jsonPath("$[2].canonicalName").value("Docker e Containers"))
                .andExpect(jsonPath("$[3].canonicalName").value("Observabilidade"))
                .andExpect(jsonPath("$[3].createdNew").value(true));
    }
}
