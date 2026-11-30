package com.trabalhaki.backend.repository;

import com.trabalhaki.backend.domain.model.SkillAlias;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SkillAliasRepository extends JpaRepository<SkillAlias, Long> {
    Optional<SkillAlias> findByNormalizedAlias(String normalizedAlias);

    List<SkillAlias> findBySkillId(Long skillId);
}
