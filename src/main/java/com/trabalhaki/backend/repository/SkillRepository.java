package com.trabalhaki.backend.repository;

import com.trabalhaki.backend.domain.model.Skill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SkillRepository extends JpaRepository<Skill, Long> {
    Optional<Skill> findByNormalizedName(String normalizedName);

    Optional<Skill> findByCanonicalNameIgnoreCase(String canonicalName);

    List<Skill> findAllByOrderByUsageCountDescCanonicalNameAsc();
}
