package com.co.activos.msel0001.domain.usecase;

import com.co.activos.msel0001.domain.model.reclutador.referral.ReferralReward;
import com.co.activos.msel0001.domain.model.reclutador.referral.ReferredBy;
import com.co.activos.msel0001.domain.model.reclutador.referral.gateway.ReferralGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Referral reward lifecycle driven by AgreementData. An active agreement moves the reward of a referred
 * user to CONTRATADO (holding period starts); an agreement that stops being active before the holding
 * period ends moves it to NO_APLICA. Rewards in any later state are never touched. Behind the feature
 * flag referral.activation.enabled (default false) and never throws: a failure here must not break
 * the agreement replication.
 */
@Service
public class ReferralActivationService {

    private static final Logger LOG = LoggerFactory.getLogger(ReferralActivationService.class);
    static final int DEFAULT_HOLD_DAYS = 30;

    private final ReferralGateway referralGateway;
    private final boolean enabled;
    private final Clock clock;

    @Autowired
    public ReferralActivationService(ReferralGateway referralGateway,
                                     @Value("${referral.activation.enabled:false}") boolean enabled) {
        this(referralGateway, enabled, Clock.systemUTC());
    }

    ReferralActivationService(ReferralGateway referralGateway, boolean enabled, Clock clock) {
        this.referralGateway = referralGateway;
        this.enabled = enabled;
        this.clock = clock;
    }

    /** The agreement is active: start (or keep) the holding period of the referral reward. */
    public void onAgreementActive(String userId, String agreementId, String requisitionNumber) {
        if (!enabled) {
            return;
        }
        try {
            Optional<ReferredBy> referredBy = referralGateway.findReferredBy(userId);
            if (!referredBy.isPresent()) {
                return;
            }
            Instant now = clock.instant();
            Instant eligibleAt = now.plus(Duration.ofDays(
                    referralGateway.findHireHoldDays().orElse(DEFAULT_HOLD_DAYS)));
            List<ReferralReward> rewards = referralGateway.findHireRewardsByReferredUser(userId);
            if (rewards.isEmpty()) {
                String rewardId = rewardId(userId, requisitionNumber, agreementId);
                referralGateway.createContratado(rewardId, referredBy.get(), userId,
                        blankToNull(requisitionNumber), agreementId, now, eligibleAt);
                LOG.info("Referral reward {} created as CONTRATADO", rewardId);
                return;
            }
            for (ReferralReward reward : rewards) {
                if (reward.isMutableByReplicator() && !sameAgreementAlreadyRecorded(reward, agreementId)) {
                    referralGateway.updateContratado(reward.getId(), agreementId, now, eligibleAt);
                    LOG.info("Referral reward {} refreshed as CONTRATADO", reward.getId());
                }
            }
        } catch (RuntimeException e) {
            LOG.error("Referral activation failed for user {}; replication continues", userId, e);
        }
    }

    /** The agreement is not active: a reward still in its holding period no longer applies. */
    public void onAgreementNotActive(String userId, String agreementId) {
        if (!enabled) {
            return;
        }
        try {
            Instant now = clock.instant();
            for (ReferralReward reward : referralGateway.findHireRewardsByReferredUser(userId)) {
                boolean sameAgreement = agreementId != null && agreementId.equals(reward.getAgreementId());
                boolean beforeEligible = reward.getEligibleAt() != null && now.isBefore(reward.getEligibleAt());
                if (reward.isMutableByReplicator() && sameAgreement && beforeEligible) {
                    referralGateway.markNoAplica(reward.getId(), now);
                    LOG.info("Referral reward {} marked NO_APLICA", reward.getId());
                }
            }
        } catch (RuntimeException e) {
            LOG.error("Referral deactivation failed for user {}; replication continues", userId, e);
        }
    }

    private boolean sameAgreementAlreadyRecorded(ReferralReward reward, String agreementId) {
        return agreementId != null && agreementId.equals(reward.getAgreementId()) && reward.getEligibleAt() != null;
    }

    /** Same shape as the backend: hire_<userId>_<requisition>, requisition sanitized to [\w-]. */
    private String rewardId(String userId, String requisitionNumber, String agreementId) {
        String ref = blankToNull(requisitionNumber) != null ? requisitionNumber : agreementId;
        return "hire_" + userId + "_" + String.valueOf(ref).replaceAll("[^\\w-]", "");
    }

    private String blankToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
