package com.trabalhaki.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trabalhaki.backend.domain.enums.SkillType;
import com.trabalhaki.backend.domain.enums.WorkModality;
import com.trabalhaki.backend.domain.model.Job;
import com.trabalhaki.backend.dto.auth.LoginRequest;
import com.trabalhaki.backend.dto.auth.LoginResponse;
import com.trabalhaki.backend.dto.auth.RegisterCandidateRequest;
import com.trabalhaki.backend.dto.auth.RegisterCompanyRequest;
import com.trabalhaki.backend.dto.candidate.UpdateCandidateProfileRequest;
import com.trabalhaki.backend.dto.chat.SendMessageRequest;
import com.trabalhaki.backend.dto.job.CreateJobRequest;
import com.trabalhaki.backend.dto.job.JobSkillRequest;
import com.trabalhaki.backend.dto.skill.ResolveSkillsRequest;
import com.trabalhaki.backend.repository.JobRepository;
import com.trabalhaki.backend.service.ContentModerationService;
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

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ContentModerationTest {

    @Autowired
    private ContentModerationService contentModerationService;

    @Autowired
    private JobRepository jobRepository;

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
    void shouldDetectDirectAndCompositeProfanityInPtAndEn() {
        assertTrue(contentModerationService.containsProfanity("Isso é uma merda"));
        assertTrue(contentModerationService.containsProfanity("Caralho, que absurdo"));
        assertTrue(contentModerationService.containsProfanity("Seu filho da puta"));
        assertTrue(contentModerationService.containsProfanity("Vai se foder"));
        assertTrue(contentModerationService.containsProfanity("You are an asshole"));
        assertTrue(contentModerationService.containsProfanity("What the fuck"));
        assertTrue(contentModerationService.containsProfanity("Son of a bitch"));
    }

    @Test
    void shouldDetectAntiEvasionTechniques() {
        // Acentos
        assertTrue(contentModerationService.containsProfanity("Seu desgraçado otário cuzão"));
        // Leetspeak
        assertTrue(contentModerationService.containsProfanity("c@r@lh0"));
        assertTrue(contentModerationService.containsProfanity("m3rd4"));
        assertTrue(contentModerationService.containsProfanity("b0st4"));
        assertTrue(contentModerationService.containsProfanity("v41 s3 f0d3r"));
        assertTrue(contentModerationService.containsProfanity("$h1t"));
        // Separadores internos
        assertTrue(contentModerationService.containsProfanity("p.u.t.a"));
        assertTrue(contentModerationService.containsProfanity("c-a-r-a-l-h-o"));
        assertTrue(contentModerationService.containsProfanity("f.d.p"));
        // Letras espaçadas
        assertTrue(contentModerationService.containsProfanity("f u c k"));
        assertTrue(contentModerationService.containsProfanity("p u t a"));
        // Caracteres repetidos
        assertTrue(contentModerationService.containsProfanity("merdaaaa"));
        assertTrue(contentModerationService.containsProfanity("pooorrrra"));
        // Caracteres invisíveis (zero-width)
        assertTrue(contentModerationService.containsProfanity("m\u200Berda"));
    }

    @Test
    void shouldNotFlagWhitelistedOrLegitimateProfessionalWords() {
        assertFalse(contentModerationService.containsProfanity("Manutenção de computador"));
        assertFalse(contentModerationService.containsProfanity("Análise de dados e classificação"));
        assertFalse(contentModerationService.containsProfanity("Assistente administrativo especialista"));
        assertFalse(contentModerationService.containsProfanity("Documentação técnica e currículo"));
        assertFalse(contentModerationService.containsProfanity("Vaga presencial em Curitiba, PR"));
        assertFalse(contentModerationService.containsProfanity("Desenvolvimento em C++ e C# com Scrum"));
        assertFalse(contentModerationService.containsProfanity("Execução de cursos em tecnologia e psicologia"));
        assertFalse(contentModerationService.containsProfanity("Java 21 com Spring Boot e R$ 5000"));
    }

    @Test
    void shouldRejectProfanityAcrossAllApiEndpointsWithStandardizedCode() throws Exception {
        String companyToken = loginAndGetToken("empresa@trabalhaki.com", "123456");
        String candidateToken = loginAndGetToken("candidato@trabalhaki.com", "123456");

        // 1. Cadastro de candidato
        mockMvc.perform(post("/api/v1/auth/register-candidate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterCandidateRequest("novo@teste.com", "123456", "João Idiota"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFANITY_DETECTED"))
                .andExpect(jsonPath("$.message", containsString("Conteúdo inadequado detectado no campo nome")));

        // 2. Cadastro de empresa
        mockMvc.perform(post("/api/v1/auth/register-company")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterCompanyRequest("emp@teste.com", "123456", "Empresa Merda LTDA", "33592510000154"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFANITY_DETECTED"))
                .andExpect(jsonPath("$.message", containsString("nome da empresa")));

        // 3. Criação de vaga com título ofensivo
        mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateJobRequest(
                                "Dev Foda c@r@lh0",
                                "Descrição profissional da vaga",
                                new BigDecimal("4000"),
                                new BigDecimal("6000"),
                                WorkModality.REMOTE,
                                null, null, "Brasil", null, null,
                                "CLT", "Pleno", 2,
                                List.of("VR"),
                                List.of(new JobSkillRequest("Java", SkillType.REQUIRED))
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFANITY_DETECTED"))
                .andExpect(jsonPath("$.message", containsString("título")));

        // 4. Atualização de perfil do candidato
        mockMvc.perform(put("/api/v1/candidates/profile/me")
                        .header("Authorization", "Bearer " + candidateToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateCandidateProfileRequest(
                                null, null, "Analista b0st4", null, null, null, null, null, null, null, null, null, null
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFANITY_DETECTED"))
                .andExpect(jsonPath("$.message", containsString("cargo desejado")));

        // 5. Criação/resolução de tag ofensiva
        mockMvc.perform(post("/api/v1/skills/resolve")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResolveSkillsRequest(List.of("p.u.t.a")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFANITY_DETECTED"));

        // 6. Mensagem de chat ofensiva pós-match
        Job demoJob = jobRepository.findAll().get(0);
        String applicantsJson = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/jobs/" + demoJob.getId() + "/applicants")
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long candidateId = objectMapper.readTree(applicantsJson).get(0).get("candidateId").asLong();

        String likeJson = mockMvc.perform(post("/api/v1/likes/company/job/" + demoJob.getId() + "/candidate/" + candidateId)
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long matchId = objectMapper.readTree(likeJson).get("matchId").asLong();

        mockMvc.perform(post("/api/v1/matches/" + matchId + "/chat/messages")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendMessageRequest("Vai se foder"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFANITY_DETECTED"))
                .andExpect(jsonPath("$.message", containsString("mensagem")));
    }
}
