package com.trabalhaki.backend.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Migra automaticamente bases legadas cuja tabela `skills` ainda possui a coluna antiga `name`
 * (sem `canonical_name`, `normalized_name`, `category`, `usage_count`, `created_by_user`),
 * executando antes da inicialização do Hibernate EntityManagerFactory.
 */
@Slf4j
@Configuration
public class SkillsSchemaMigration {

    @Bean(name = "skillsSchemaMigrationRunner")
    public SkillsMigrationRunner skillsSchemaMigrationRunner(DataSource dataSource) {
        SkillsMigrationRunner runner = new SkillsMigrationRunner(dataSource);
        runner.migrateIfNeeded();
        return runner;
    }

    @Bean
    public static BeanFactoryPostProcessor entityManagerDependsOnSkillsMigration() {
        return new BeanFactoryPostProcessor() {
            @Override
            public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
                if (beanFactory.containsBeanDefinition("entityManagerFactory")) {
                    BeanDefinition emfDef = beanFactory.getBeanDefinition("entityManagerFactory");
                    String[] existing = emfDef.getDependsOn();
                    List<String> updated = existing == null
                            ? new ArrayList<>()
                            : new ArrayList<>(Arrays.asList(existing));
                    if (!updated.contains("skillsSchemaMigrationRunner")) {
                        updated.add("skillsSchemaMigrationRunner");
                    }
                    emfDef.setDependsOn(updated.toArray(String[]::new));
                }
            }
        };
    }

    public static class SkillsMigrationRunner {
        private final DataSource dataSource;

        public SkillsMigrationRunner(DataSource dataSource) {
            this.dataSource = dataSource;
        }

        public void migrateIfNeeded() {
            try (Connection conn = dataSource.getConnection()) {
                DatabaseMetaData meta = conn.getMetaData();
                String actualTableName = findExistingTableName(meta, conn.getCatalog(), "skills");
                if (actualTableName == null) {
                    return;
                }

                Set<String> columns = getColumnNames(meta, conn.getCatalog(), actualTableName);
                boolean hasLegacyName = columns.contains("name");
                boolean missingSemanticColumns = !columns.contains("canonical_name")
                        || !columns.contains("normalized_name")
                        || !columns.contains("category")
                        || !columns.contains("usage_count")
                        || !columns.contains("created_by_user");

                if (!hasLegacyName && !missingSemanticColumns) {
                    return;
                }

                String productName = meta.getDatabaseProductName() == null
                        ? ""
                        : meta.getDatabaseProductName().toLowerCase(Locale.ROOT);
                boolean isH2 = productName.contains("h2");
                boolean originalAutoCommit = conn.getAutoCommit();
                conn.setAutoCommit(false);

                try {
                    log.info("Migrando tabela legada 'skills' para o schema semântico (banco: {})...", productName);

                    try (Statement st = conn.createStatement()) {
                        if (!columns.contains("canonical_name")) {
                            st.execute("ALTER TABLE skills ADD COLUMN canonical_name VARCHAR(100) NULL");
                        }
                        if (!columns.contains("normalized_name")) {
                            st.execute("ALTER TABLE skills ADD COLUMN normalized_name VARCHAR(120) NULL");
                        }
                        if (!columns.contains("category")) {
                            st.execute("ALTER TABLE skills ADD COLUMN category VARCHAR(30) NOT NULL DEFAULT 'GENERAL'");
                        }
                        if (!columns.contains("usage_count")) {
                            st.execute("ALTER TABLE skills ADD COLUMN usage_count BIGINT NOT NULL DEFAULT 0");
                        }
                        if (!columns.contains("created_by_user")) {
                            st.execute("ALTER TABLE skills ADD COLUMN created_by_user BOOLEAN NOT NULL DEFAULT FALSE");
                        }
                    }

                    backfillAndDeduplicateSkills(conn, hasLegacyName);

                    if (hasLegacyName) {
                        try (Statement st = conn.createStatement()) {
                            st.execute("ALTER TABLE skills DROP COLUMN name");
                        }
                    }

                    try (Statement st = conn.createStatement()) {
                        if (isH2) {
                            st.execute("ALTER TABLE skills ALTER COLUMN canonical_name SET NOT NULL");
                            st.execute("ALTER TABLE skills ALTER COLUMN normalized_name SET NOT NULL");
                        } else {
                            st.execute("ALTER TABLE skills MODIFY COLUMN canonical_name VARCHAR(100) NOT NULL");
                            st.execute("ALTER TABLE skills MODIFY COLUMN normalized_name VARCHAR(120) NOT NULL");
                        }
                    }

                    conn.commit();
                    log.info("Migração da tabela 'skills' concluída com sucesso.");
                } catch (Exception ex) {
                    try {
                        conn.rollback();
                    } catch (SQLException ignored) {
                        // ignore rollback error
                    }
                    throw ex;
                } finally {
                    try {
                        conn.setAutoCommit(originalAutoCommit);
                    } catch (SQLException ignored) {
                        // ignore autoCommit restore error
                    }
                }
            } catch (Exception e) {
                log.error("Falha ao migrar tabela legada 'skills': {}", e.getMessage(), e);
                throw new IllegalStateException("Falha ao migrar tabela legada 'skills'", e);
            }
        }

        private void backfillAndDeduplicateSkills(Connection conn, boolean hasLegacyName) throws SQLException {
            String selectSql = hasLegacyName
                    ? "SELECT id, name, canonical_name, normalized_name FROM skills ORDER BY id ASC"
                    : "SELECT id, canonical_name AS name, canonical_name, normalized_name FROM skills ORDER BY id ASC";

            record Row(long id, String legacyName, String canonicalName, String normalizedName) {}
            List<Row> rows = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(selectSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new Row(
                            rs.getLong("id"),
                            rs.getString("name"),
                            rs.getString("canonical_name"),
                            rs.getString("normalized_name")
                    ));
                }
            }

            Map<String, Long> keptByNormalized = new HashMap<>();
            Map<String, Long> keptByCanonicalLower = new HashMap<>();
            boolean hasJobSkills = findExistingTableName(conn.getMetaData(), conn.getCatalog(), "job_skills") != null;
            boolean hasCandidateSkills = findExistingTableName(conn.getMetaData(), conn.getCatalog(), "candidate_skills") != null;

            for (Row row : rows) {
                String source = (row.canonicalName() != null && !row.canonicalName().isBlank())
                        ? row.canonicalName().trim()
                        : (row.legacyName() != null ? row.legacyName().trim() : "");
                if (source.isBlank()) {
                    source = "Skill " + row.id();
                }
                if (source.length() > 100) {
                    source = source.substring(0, 100);
                }

                String normalized = (row.normalizedName() != null && !row.normalizedName().isBlank())
                        ? normalize(row.normalizedName())
                        : normalize(source);
                if (normalized.isBlank()) {
                    normalized = "skill " + row.id();
                }

                Long existingId = keptByNormalized.get(normalized);
                if (existingId == null) {
                    existingId = keptByCanonicalLower.get(source.toLowerCase(Locale.ROOT));
                }

                if (existingId != null && !existingId.equals(row.id())) {
                    mergeDuplicateSkill(conn, row.id(), existingId, hasJobSkills, hasCandidateSkills);
                    continue;
                }

                keptByNormalized.put(normalized, row.id());
                keptByCanonicalLower.put(source.toLowerCase(Locale.ROOT), row.id());

                try (PreparedStatement updatePs = conn.prepareStatement(
                        "UPDATE skills SET canonical_name = ?, normalized_name = ?, " +
                                "category = COALESCE(NULLIF(category, ''), 'GENERAL'), " +
                                "usage_count = COALESCE(usage_count, 0), " +
                                "created_by_user = COALESCE(created_by_user, FALSE) " +
                                "WHERE id = ?")) {
                    updatePs.setString(1, source);
                    updatePs.setString(2, normalized);
                    updatePs.setLong(3, row.id());
                    updatePs.executeUpdate();
                }
            }
        }

        private void mergeDuplicateSkill(
                Connection conn,
                long duplicateId,
                long targetId,
                boolean hasJobSkills,
                boolean hasCandidateSkills
        ) throws SQLException {
            if (hasJobSkills) {
                try (PreparedStatement delConflicts = conn.prepareStatement(
                        "DELETE FROM job_skills WHERE skill_id = ? AND job_id IN (" +
                                "SELECT job_id FROM (SELECT job_id FROM job_skills WHERE skill_id = ?) AS existing_js)")) {
                    delConflicts.setLong(1, duplicateId);
                    delConflicts.setLong(2, targetId);
                    delConflicts.executeUpdate();
                }
                try (PreparedStatement reassign = conn.prepareStatement(
                        "UPDATE job_skills SET skill_id = ? WHERE skill_id = ?")) {
                    reassign.setLong(1, targetId);
                    reassign.setLong(2, duplicateId);
                    reassign.executeUpdate();
                }
            }

            if (hasCandidateSkills) {
                try (PreparedStatement delConflicts = conn.prepareStatement(
                        "DELETE FROM candidate_skills WHERE skill_id = ? AND candidate_id IN (" +
                                "SELECT candidate_id FROM (SELECT candidate_id FROM candidate_skills WHERE skill_id = ?) AS existing_cs)")) {
                    delConflicts.setLong(1, duplicateId);
                    delConflicts.setLong(2, targetId);
                    delConflicts.executeUpdate();
                }
                try (PreparedStatement reassign = conn.prepareStatement(
                        "UPDATE candidate_skills SET skill_id = ? WHERE skill_id = ?")) {
                    reassign.setLong(1, targetId);
                    reassign.setLong(2, duplicateId);
                    reassign.executeUpdate();
                }
            }

            try (PreparedStatement delSkill = conn.prepareStatement("DELETE FROM skills WHERE id = ?")) {
                delSkill.setLong(1, duplicateId);
                delSkill.executeUpdate();
            }
        }

        private static String findExistingTableName(DatabaseMetaData meta, String catalog, String tableName) throws SQLException {
            for (String candidate : List.of(tableName, tableName.toUpperCase(Locale.ROOT), tableName.toLowerCase(Locale.ROOT))) {
                try (ResultSet rs = meta.getTables(catalog, null, candidate, new String[]{"TABLE"})) {
                    if (rs.next()) {
                        return rs.getString("TABLE_NAME");
                    }
                }
            }
            return null;
        }

        private static Set<String> getColumnNames(DatabaseMetaData meta, String catalog, String tableName) throws SQLException {
            Set<String> cols = new HashSet<>();
            try (ResultSet rs = meta.getColumns(catalog, null, tableName, null)) {
                while (rs.next()) {
                    String col = rs.getString("COLUMN_NAME");
                    if (col != null) {
                        cols.add(col.toLowerCase(Locale.ROOT));
                    }
                }
            }
            return cols;
        }

        private static String normalize(String raw) {
            if (raw == null) {
                return "";
            }
            String decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
                    .replaceAll("\\p{M}+", "")
                    .toLowerCase(Locale.ROOT);
            String cleaned = decomposed.replaceAll("[^a-z0-9+#\\s]", " ");
            return cleaned.replaceAll("\\s+", " ").trim();
        }
    }
}
