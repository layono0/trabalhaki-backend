package com.trabalhaki.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.trabalhaki.backend.config.SkillsSchemaMigration;
import com.trabalhaki.backend.domain.enums.ProcessStatus;
import com.trabalhaki.backend.domain.enums.SkillType;
import com.trabalhaki.backend.domain.enums.WorkModality;
import com.trabalhaki.backend.dto.auth.LoginRequest;
import com.trabalhaki.backend.dto.auth.LoginResponse;
import com.trabalhaki.backend.dto.chat.SendMessageRequest;
import com.trabalhaki.backend.dto.job.CreateJobRequest;
import com.trabalhaki.backend.dto.job.JobSkillRequest;
import com.trabalhaki.backend.dto.process.AdvanceProcessRequest;
import com.trabalhaki.backend.repository.CandidateProfileRepository;
import com.trabalhaki.backend.repository.JobMatchRepository;
import com.trabalhaki.backend.repository.JobRepository;
import com.trabalhaki.backend.service.JobService;
import com.trabalhaki.backend.service.LikeService;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ClosedJobAndConversationDeletionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JobService jobService;

    @Autowired
    private LikeService likeService;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobMatchRepository jobMatchRepository;

    @Autowired
    private CandidateProfileRepository candidateProfileRepository;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private String loginAndGetToken(String email, String password) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readValue(response, LoginResponse.class).getAccessToken();
    }

    @Test
    void shouldDeleteClosedJobWithMatchesAndHideGhostApplicants() throws Exception {
        String companyToken = loginAndGetToken("empresa@trabalhaki.com", "123456");

        var job = jobService.createJob("empresa@trabalhaki.com", new CreateJobRequest(
                "Engenheiro Backend Temporário",
                "Vaga para testar encerramento, fila fantasma e exclusão permanente",
                new BigDecimal("5000.00"),
                new BigDecimal("7000.00"),
                WorkModality.REMOTE,
                null, null, "Brasil", null, null,
                "CLT", "Pleno", 2,
                List.of("Vale Refeição"),
                List.of(new JobSkillRequest("Java", SkillType.REQUIRED))
        ));

        // Active job cannot be deleted before closing
        mockMvc.perform(delete("/api/v1/jobs/" + job.id())
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isBadRequest());

        // Two candidates apply; one matches and exchanges a message, one stays pending
        likeService.candidateLikeJob("candidato@trabalhaki.com", job.id());
        likeService.candidateLikeJob("mariana.rocha@trabalhaki.com", job.id());
        Long joaoId = candidateProfileRepository.findAll().stream()
                .filter(c -> c.getUser().getEmail().equals("candidato@trabalhaki.com"))
                .findFirst().orElseThrow().getId();
        var matchRes = likeService.companyLikeCandidate("empresa@trabalhaki.com", job.id(), joaoId);
        assertTrue(matchRes.isMatch());
        Long matchId = matchRes.matchId();

        mockMvc.perform(post("/api/v1/matches/" + matchId + "/chat/messages")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendMessageRequest("Olá João!"))))
                .andExpect(status().isCreated());

        // Close the job
        mockMvc.perform(patch("/api/v1/jobs/" + job.id() + "/close")
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.pendingApplicantsCount").value(0));

        // Closed job must NOT return ghost applicants in swipe queue
        mockMvc.perform(get("/api/v1/jobs/" + job.id() + "/applicants")
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Match response marks conversation as closed when job is CLOSED
        mockMvc.perform(get("/api/v1/matches/" + matchId)
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobStatus").value("CLOSED"))
                .andExpect(jsonPath("$.conversationClosed").value(true));

        // Sending new messages to closed job conversation is rejected
        mockMvc.perform(post("/api/v1/matches/" + matchId + "/chat/messages")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendMessageRequest("Nova mensagem"))))
                .andExpect(status().isBadRequest());

        // Delete closed job permanently (cascading matches, conversations, messages, likes)
        mockMvc.perform(delete("/api/v1/jobs/" + job.id())
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isNoContent());

        assertTrue(jobRepository.findById(job.id()).isEmpty());
        assertTrue(jobMatchRepository.findById(matchId).isEmpty());
    }

    @Test
    void shouldDeleteClosedConversationAndBlockDeletingOpenConversation() throws Exception {
        String companyToken = loginAndGetToken("empresa@trabalhaki.com", "123456");

        var job = jobService.createJob("empresa@trabalhaki.com", new CreateJobRequest(
                "Especialista DevOps",
                "Vaga para testar exclusão de conversa encerrada",
                new BigDecimal("6000.00"),
                new BigDecimal("9000.00"),
                WorkModality.REMOTE,
                null, null, "Brasil", null, null,
                "CLT", "Pleno", 3,
                List.of(),
                List.of(new JobSkillRequest("Docker", SkillType.REQUIRED))
        ));

        likeService.candidateLikeJob("candidato@trabalhaki.com", job.id());
        Long joaoId = candidateProfileRepository.findAll().stream()
                .filter(c -> c.getUser().getEmail().equals("candidato@trabalhaki.com"))
                .findFirst().orElseThrow().getId();
        Long matchId = likeService.companyLikeCandidate("empresa@trabalhaki.com", job.id(), joaoId).matchId();

        // Active conversation cannot be deleted
        mockMvc.perform(delete("/api/v1/matches/" + matchId + "/chat")
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isBadRequest());

        // Reject candidate in selection process -> conversation becomes closed
        mockMvc.perform(patch("/api/v1/matches/" + matchId + "/process/advance")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AdvanceProcessRequest(ProcessStatus.REJECTED, "Perfil desalinhado"))))
                .andExpect(status().isOk());

        // Now deleting closed conversation succeeds
        mockMvc.perform(delete("/api/v1/matches/" + matchId + "/chat")
                        .header("Authorization", "Bearer " + companyToken))
                .andExpect(status().isNoContent());

        assertTrue(jobMatchRepository.findById(matchId).isEmpty());
    }

    @Test
    void shouldRegisterSkillsViaRestForCandidateFlutterPayloadAndWebJobPayload() throws Exception {
        String candidateToken = loginAndGetToken("candidato@trabalhaki.com", "123456");
        String companyToken = loginAndGetToken("empresa@trabalhaki.com", "123456");

        // Flutter CandidateProfile.toJson() sends both skillNames and skills
        String flutterPayload = """
                {
                  "name": "João Silva",
                  "desiredRole": "Dev Fullstack",
                  "area": "Tecnologia",
                  "experienceYears": 4,
                  "education": "Ciência da Computação",
                  "city": "São Paulo",
                  "state": "SP",
                  "country": "Brasil",
                  "minimumSalaryExpectation": 5500,
                  "preferredModality": "REMOTE",
                  "preferredContractType": "CLT",
                  "skillNames": ["JS", "Kubernetes", "Arquitetura Hexagonal"],
                  "skills": ["JS", "Kubernetes", "Arquitetura Hexagonal"]
                }
                """;

        mockMvc.perform(put("/api/v1/candidates/profile/me")
                        .header("Authorization", "Bearer " + candidateToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(flutterPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.skills", containsInAnyOrder(
                        "JavaScript",
                        "Docker e Containers",
                        "Arquitetura Hexagonal"
                )));

        String webJobPayload = """
                {
                  "title": "Engenheiro de Plataforma",
                  "description": "Construir pipelines e APIs escaláveis.",
                  "minimumSalary": 7000,
                  "maximumSalary": 10000,
                  "modality": "REMOTE",
                  "country": "Brasil",
                  "contractType": "CLT",
                  "seniorityLevel": "Sênior",
                  "experienceYears": 4,
                  "benefits": ["Plano de Saúde"],
                  "skills": [
                    {"skillName": "ReactJS", "skillType": "REQUIRED"},
                    {"skillName": "Observabilidade Cloud", "skillType": "PREFERRED"}
                  ]
                }
                """;

        mockMvc.perform(post("/api/v1/jobs")
                        .header("Authorization", "Bearer " + companyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webJobPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.skills", hasSize(2)))
                .andExpect(jsonPath("$.skills[0].skillName").value("React"))
                .andExpect(jsonPath("$.skills[1].skillName").value("Observabilidade Cloud"));
    }

    @Test
    void shouldMigrateLegacySkillsTableWithNameColumnToSemanticSchema() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:legacy_skills_test;MODE=MySQL;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute("DROP TABLE IF EXISTS candidate_skills");
            st.execute("DROP TABLE IF EXISTS job_skills");
            st.execute("DROP TABLE IF EXISTS skills");
            st.execute("CREATE TABLE skills (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100) NOT NULL UNIQUE)");
            st.execute("CREATE TABLE job_skills (id BIGINT AUTO_INCREMENT PRIMARY KEY, job_id BIGINT NOT NULL, skill_id BIGINT NOT NULL)");
            st.execute("INSERT INTO skills (id, name) VALUES (1, 'Java'), (2, 'Spring Boot'), (3, 'Node.js')");
            st.execute("INSERT INTO job_skills (job_id, skill_id) VALUES (10, 1), (10, 3)");
        }

        SkillsSchemaMigration.SkillsMigrationRunner runner = new SkillsSchemaMigration.SkillsMigrationRunner(ds);
        runner.migrateIfNeeded();
        // Second call must be idempotent
        runner.migrateIfNeeded();

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT id, canonical_name, normalized_name, category, usage_count, created_by_user FROM skills ORDER BY id")) {
                assertTrue(rs.next());
                assertEquals("Java", rs.getString("canonical_name"));
                assertEquals("java", rs.getString("normalized_name"));
                assertEquals("GENERAL", rs.getString("category"));

                assertTrue(rs.next());
                assertEquals("Spring Boot", rs.getString("canonical_name"));
                assertEquals("spring boot", rs.getString("normalized_name"));

                assertTrue(rs.next());
                assertEquals("Node.js", rs.getString("canonical_name"));
                assertEquals("node js", rs.getString("normalized_name"));
            }

            // Legacy 'name' column must be gone so inserts using canonical_name succeed
            st.execute("INSERT INTO skills (canonical_name, normalized_name, category, usage_count, created_by_user) " +
                    "VALUES ('GraphQL', 'graphql', 'TECH', 0, TRUE)");
        }
    }
}
