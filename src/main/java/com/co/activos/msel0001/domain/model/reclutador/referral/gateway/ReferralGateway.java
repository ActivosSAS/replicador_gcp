package com.co.activos.msel0001.domain.model.reclutador.referral.gateway;

import com.co.activos.msel0001.domain.model.reclutador.referral.ReferralReward;
import com.co.activos.msel0001.domain.model.reclutador.referral.ReferredBy;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ReferralGateway {

    Optional<ReferredBy> findReferredBy(String userId);

    /** Hold days from system_parameters (REFERRAL_HIRE_HOLD_DAYS), if configured and valid. */
    Optional<Integer> findHireHoldDays();

    /** All hire rewards of the referred user, whatever their id or status. */
    List<ReferralReward> findHireRewardsByReferredUser(String userId);

    /** Creates the reward document; fails if it already exists. */
    void createContratado(String rewardId, ReferredBy referredBy, String userId, String requisitionNumber,
                          String agreementId, Instant contractStartAt, Instant eligibleAt);

    /** Refreshes a reward that is still in its holding period. */
    void updateContratado(String rewardId, String agreementId, Instant contractStartAt, Instant eligibleAt);

    void markNoAplica(String rewardId, Instant at);
}
