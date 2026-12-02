package com.celestia.agent.persistence.repository;

import com.celestia.agent.persistence.entity.OnboardingDraftEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OnboardingDraftRepository extends JpaRepository<OnboardingDraftEntity, Long> {

    Optional<OnboardingDraftEntity> findByUserId(Long userId);

    long countByUserId(Long userId);

    /**
     * "Forget me" (SPEC-017 FR-028), and also what completion calls: a draft's
     * purpose ends the moment {@code birth_data} exists.
     */
    void deleteByUserId(Long userId);
}
