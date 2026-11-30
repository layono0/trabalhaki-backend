package com.trabalhaki.backend.domain.model;

import com.trabalhaki.backend.domain.enums.SkillCategory;
import jakarta.persistence.*;
import lombok.*;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "skills", indexes = {
        @Index(name = "idx_skills_normalized_name", columnList = "normalized_name"),
        @Index(name = "idx_skills_category", columnList = "category")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Skill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "canonical_name", nullable = false, unique = true, length = 100)
    private String canonicalName;

    @Column(name = "normalized_name", nullable = false, unique = true, length = 120)
    private String normalizedName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private SkillCategory category = SkillCategory.GENERAL;

    @Column(name = "usage_count", nullable = false)
    @Builder.Default
    private Long usageCount = 0L;

    @Column(name = "created_by_user", nullable = false)
    @Builder.Default
    private Boolean createdByUser = false;

    @OneToMany(mappedBy = "skill", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<SkillAlias> aliases = new ArrayList<>();

    public String getName() {
        return canonicalName;
    }
}
