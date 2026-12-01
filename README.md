# Trabalhaki — API REST Back-end

API REST central da plataforma **Trabalhaki**, construída em **Java 21** com **Spring Boot 4.1.1**, responsável por autenticação JWT, validação estrutural de CNPJ, motor determinístico de compatibilidade explicada (0–100), regras de interesse recíproco (match com snapshots congelados), chat pós-match, controle de etapas seletivas e upload seguro de imagens.

[![Java](https://img.shields.io/badge/Java-21-12152E?style=flat-square)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-0F6B3A?style=flat-square)](https://spring.io/projects/spring-boot)
[![MariaDB](https://img.shields.io/badge/MariaDB%20%2F%20H2-JPA%20%2F%20Hibernate-393BE7?style=flat-square)](https://mariadb.org/)
[![Tests](https://img.shields.io/badge/JUnit%205-45%20testes%20aprovados-0F6B3A?style=flat-square)](https://junit.org/junit5/)

---

## Repositórios do Ecossistema Trabalhaki

| Módulo | Tecnologia | Repositório |
|---|---|---|
| **API REST e Regras de Negócio** | Java 21 + Spring Boot 4.1 | [`layono0/trabalhaki-backend`](https://github.com/layono0/trabalhaki-backend) |
| **Portal Web (Empresas)** | React 19 + TypeScript + Vite | [`layono0/trabalhaki-web`](https://github.com/layono0/trabalhaki-web) |
| **Aplicativo Mobile (Candidatos)** | Flutter + Dart | [`layono0/trabalhaki-frontend`](https://github.com/layono0/trabalhaki-frontend) |

---

## Arquitetura e Camadas

O servidor segue arquitetura em camadas bem definidas (`controller` → `service` → `repository` → `domain`) com documentação interativa OpenAPI/Swagger (`/swagger-ui.html`) e persistência via Spring Data JPA / Hibernate em **MariaDB** (produção) ou **H2 em memória** (perfil `h2` / testes).

```text
trabalhaki-backend/
├── pom.xml                                  # Dependências Maven (Spring Web, JPA, Security, JJWT, SpringDoc)
├── schema.sql                               # Script DDL completo das 16 tabelas relacionais + seeds
├── trabalhaki-cert-validator/               # Microserviço Python embarcado de validação antifraude de certificados
└── src/
    ├── main/java/com/trabalhaki/backend/
    │   ├── config/                          # SecurityConfig, DataInitializer, CertValidatorProcessManager
    │   ├── controller/                      # 10 Controllers REST (/api/v1/*)
    │   ├── domain/                          # 16 Entidades JPA e 8 Enums de domínio
    │   ├── dto/                             # DTOs de entrada e resposta validados com Bean Validation
    │   ├── exception/                       # GlobalExceptionHandler e exceções de regra de negócio
    │   ├── repository/                      # 14 repositórios Spring Data JPA
    │   ├── security/                        # JwtTokenProvider, filtro JWT e UserDetailsService
    │   └── service/                         # MatchingAlgorithmService, CertificateVerificationService, LikeService, etc.
    └── test/java/com/trabalhaki/backend/    # Suíte automatizada (JUnit 5 + MockMvc)
```

---

## Motor de Compatibilidade Explicada (0–100 pontos)

O serviço `MatchingAlgorithmService` calcula uma pontuação determinística e retorna o detalhamento textual por critério:

| Critério | Peso Máximo | Regra de Cálculo |
|---|---:|---|
| Competências obrigatórias (`REQUIRED`) | 35 pts | Proporção de habilidades obrigatórias presentes no perfil |
| Competências diferenciais (`PREFERRED`) | 15 pts | Proporção de habilidades desejáveis atendidas |
| Experiência profissional | 20 pts | Integral ao atingir o mínimo exigido; proporcional abaixo |
| Pretensão salarial | 15 pts | Integral quando compatível com o teto da vaga; descontos progressivos acima |
| Modalidade e localização | 15 pts | Remoto recebe pontuação integral; presencial/híbrido avalia preferência + cidade/UF |

---

## Principais Endpoints REST (`/api/v1`)

| Domínio | Métodos e Rotas | Descrição |
|---|---|---|
| **Autenticação** | `POST /auth/register-candidate`, `POST /auth/register-company`, `POST /auth/login`, `POST /auth/refresh`, `GET /auth/me` | Cadastro (com validação de CNPJ), autenticação JWT e renovação de sessão |
| **Candidatos** | `GET /candidates/profile/me`, `PUT /candidates/profile/me`, `POST /candidates/profile/me/photo`, `GET /candidates/{id}/profile` | Perfil estruturado, competências, completude e upload seguro de foto |
| **Empresas** | `GET /companies/me`, `PUT /companies/me`, `POST /companies/me/logo`, `GET/POST /companies/members`, `GET /companies/{id}` | Dados institucionais, logotipo e equipe (`ADMIN` / `RECRUITER` — adição de membros exclusiva do plano `PREMIUM`) |
| **Vagas (CRUD)** | `POST /jobs`, `GET /jobs`, `GET /jobs/my`, `GET /jobs/{id}`, `PUT /jobs/{id}`, `PATCH /jobs/{id}/close`, `DELETE /jobs/{id}`, `GET /jobs/{id}/applicants` | Ciclo de vida completo da vaga, limite de 3 vagas ativas no plano gratuito, exclusão permanente de vagas encerradas e fila de interessados (bloqueando vagas encerradas) |
| **Recomendações** | `GET /recommendations/jobs`, `GET /recommendations/candidates` | Ranqueamento ordenado por compatibilidade com filtros (modalidade, estado, salário mínimo, paginação) |
| **Interesses & Passes** | `POST /likes/candidate/job/{jobId}`, `GET /likes/candidate/my`, `POST /likes/company/job/{jobId}/candidate/{candidateId}`, `POST/DELETE .../pass` | Demonstração unilateral, detecção de match recíproco e descarte reversível |
| **Matches & Chat** | `GET /matches`, `GET /matches/{id}`, `DELETE /matches/{id}`, `GET /matches/{matchId}/chat`, `POST /matches/{matchId}/chat/messages`, `DELETE /matches/{matchId}/chat` | Matches com snapshots congelados, chat (primeira mensagem exclusiva da empresa) e exclusão de conversas encerradas |
| **Competências (Tags)** | `GET /skills/search?q=...`, `POST /skills/resolve` | Autocomplete com sinônimos (`JS → JavaScript`), similaridade e criação automática |
| **Tempo Real (STOMP/WS)** | `ws://localhost:8080/ws` (`/app/matches/{id}/chat`, `/typing`, `/call`) | Mensagens ao vivo, indicador de digitação e sinalização WebRTC (áudio/vídeo) |
| **Processo Seletivo** | `GET /matches/{matchId}/process`, `PATCH /matches/{matchId}/process/advance`, `POST /matches/{matchId}/process/withdraw` | Avanço de etapas (`MATCHED`, `IN_REVIEW`, `INTERVIEW`, `APPROVED`, `REJECTED`, `WITHDRAWN`) com auditoria |
| **Arquivos** | `GET /files/{filename}` | Servir imagens validadas (máx. 3 MB, checagem de magic bytes e proteção contra path traversal) |

---

## Como Executar Localmente

### Pré-requisitos
- JDK 21 (`JAVA_HOME` configurado)
- Python 3 + Flask (`pip install -r trabalhaki-cert-validator/requirements.txt`) — iniciado automaticamente junto com o back-end na porta `8090` (`cert.validator.auto-start=true`)
- Opcional: MariaDB 10.5+ (ou usar o perfil em memória `h2` sem instalação externa)

### Comandos

```bash
# 1. Executar com banco H2 em memória (pronto para testes e depuração local)
./mvnw spring-boot:run -Dspring-boot.run.profiles=h2

# 2. Acessar documentação interativa OpenAPI / Swagger UI
# http://localhost:8080/swagger-ui.html

# 3. Acessar console web do banco H2 (quando perfil h2 estiver ativo)
# http://localhost:8080/h2-console

# 4. Executar a suíte completa de testes automatizados (45 testes)
./mvnw test
```

> **Seed de dados demonstrativos:** desabilitado por padrão em `application.properties` (`trabalhaki.seed.demo-data=false`) e ativo apenas em testes (`application-test.properties`). O catálogo real de competências (`seedSkills`) e a migração automática do schema de skills (`SkillsSchemaMigration`) executam normalmente em toda inicialização.

---

## Como Testar Localmente os Novos Recursos

1. **Sinônimos e Normalização Semântica de Tags:**
   - Faça `GET http://localhost:8080/api/v1/skills/search?q=JS` → retorna `canonicalName: "JavaScript"` com `matchedAlias: "JS"`.
   - Faça `POST /api/v1/skills/resolve` com `{"skills": ["ReactJS", "SAC", "Nova Skill"]}` → unifica sinônimos e cria tags inéditas automaticamente.
2. **Filtro Anti-Xingamento (`PROFANITY_DETECTED`):**
   - Envie `POST /api/v1/jobs` ou `POST /api/v1/matches/{id}/chat/messages` com `p.u.t.a` ou `c@r@lh0`: a API retorna HTTP `400` com `code: "PROFANITY_DETECTED"`.
   - Termos legítimos como `computador`, `análise`, `assistente`, `classificação`, `especialista` e `documentação` passam normalmente via *whitelist*.
3. **Chat em Tempo Real & WebRTC (WebSocket STOMP):**
   - Conecte duas sessões (ex.: Portal Web + App Flutter ou duas abas) em `ws://localhost:8080/ws` enviando `Authorization: Bearer <JWT>`.
   - Após a primeira mensagem da empresa, inicie uma chamada de voz ou vídeo; os eventos de início, recusa e duração ficam auditados no histórico do chat.
4. **Exclusão de Vagas/Conversas Encerradas e Regra de Equipe Premium:**
   - Vagas com status `CLOSED` podem ser removidas permanentemente via `DELETE /api/v1/jobs/{id}` (retorna `204`) e não expõem candidatos em `GET /api/v1/jobs/{id}/applicants`.
   - Conversas encerradas podem ser excluídas via `DELETE /api/v1/matches/{id}/chat` ou `DELETE /api/v1/matches/{id}`.
   - `POST /api/v1/companies/members` exige `PlanType.PREMIUM` (retorna `400` para contas `FREE`).

---

## Qualidade e Testes Automatizados

- **45/45 testes aprovados** via `./mvnw test` (incluindo `ClosedJobAndConversationDeletionTest`, `EmployerPortalIntegrationTest`, `SkillNormalizationAndMatchingTest`, `ContentModerationTest`, `RealtimeChatAndCallSignalingTest`, `OpenApiDocsTest`, `CertificateVerificationIntegrationTest` e toda a suíte original).
