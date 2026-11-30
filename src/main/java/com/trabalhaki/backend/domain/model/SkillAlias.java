package com.trabalhaki.backend.domain.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "skill_aliases", indexes = {
        @Index(name = "idx_skill_aliases_skill", columnList = "skill_id"),
        @Index(name = "idx_skill_aliases_normalized", columnList = "normalized_alias")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SkillAlias {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "skill_id", nullable = false)
    private Skill skill;

    @Column(name = "alias_name", nullable = false, length = 100)
    private String aliasName;

    @Column(name = "normalized_alias", nullable = false, unique = true, length = 120)
    private String normalizedAlias;
}
