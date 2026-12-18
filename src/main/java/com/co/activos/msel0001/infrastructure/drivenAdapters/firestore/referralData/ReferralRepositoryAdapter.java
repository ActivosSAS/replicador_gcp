package com.co.activos.msel0001.infrastructure.drivenAdapters.firestore.referralData;

import com.co.activos.msel0001.domain.model.reclutador.referral.ReferralReward;
import com.co.activos.msel0001.domain.model.reclutador.referral.ReferredBy;
import com.co.activos.msel0001.domain.model.reclutador.referral.gateway.ReferralGateway;
import com.google.api.core.ApiFuture;
import com.google.cloud.Timestamp;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.QueryDocumentSnapshot;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

@Repository
public class ReferralRepositoryAdapter implements ReferralGateway {

    static final String USERS = "Users";
    static final String REWARDS = "ReferralRewards";
    static final String PARAMETERS = "system_parameters";
    static final String HOLD_DAYS_KEY = "REFERRAL_HIRE_HOLD_DAYS";

    private final Firestore firestore;

    public ReferralRepositoryAdapter(Firestore firestore) {
        this.firestore = firestore;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<ReferredBy> findReferredBy(String userId) {
        DocumentSnapshot user = await(firestore.collection(USERS).document(userId).get(),
                "Error reading user " + userId);
        if (!user.exists()) {
            return Optional.empty();
        }
        Object raw = user.get("referredBy");
        if (!(raw instanceof Map)) {
            return Optional.empty();
        }
        Map<String, Object> map = (Map<String, Object>) raw;
        String referrerId = asString(map.get("userId"));
        if (referrerId == null || referrerId.trim().isEmpty()) {
            return Optional.empty();
        }
        String name = String.join(" ",
                nullToEmpty(user.getString("name")), nullToEmpty(user.getString("lastName"))).trim();
        return Optional.of(ReferredBy.builder()
                .referrerId(referrerId)
                .referrerName(nullToEmpty(asString(map.get("name"))))
                .offerId(asString(map.get("offerId")))
                .referredName(name)
                .build());
    }

    @Override
    public Optional<Integer> findHireHoldDays() {
        List<QueryDocumentSnapshot> docs = await(firestore.collection(PARAMETERS)
                .whereEqualTo("key", HOLD_DAYS_KEY).limit(1).get(),
                "Error reading " + HOLD_DAYS_KEY).getDocuments();
        if (docs.isEmpty()) {
            return Optional.empty();
        }
        try {
            int days = (int) Math.floor(Double.parseDouble(String.valueOf(docs.get(0).get("value")).trim()));
            return days < 0 ? Optional.empty() : Optional.of(days);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    @Override
    public List<ReferralReward> findHireRewardsByReferredUser(String userId) {
        List<QueryDocumentSnapshot> docs = await(firestore.collection(REWARDS)
                .whereEqualTo("referredUserId", userId).whereEqualTo("event", "hire").get(),
                "Error reading rewards of user " + userId).getDocuments();
        List<ReferralReward> rewards = new ArrayList<>();
        for (QueryDocumentSnapshot doc : docs) {
            Timestamp eligible = doc.getTimestamp("eligibleAt");
            rewards.add(ReferralReward.builder()
                    .id(doc.getId())
                    .status(doc.getString("status"))
                    .agreementId(doc.getString("agreementId"))
                    .eligibleAt(eligible == null ? null : eligible.toDate().toInstant())
                    .build());
        }
        return rewards;
    }

    @Override
    public void createContratado(String rewardId, ReferredBy referredBy, String userId, String requisitionNumber,
                                 String agreementId, Instant contractStartAt, Instant eligibleAt) {
        Map<String, Object> data = new HashMap<>();
        data.put("event", "hire");
        data.put("status", ReferralReward.CONTRATADO);
        data.put("referrerId", referredBy.getReferrerId());
        data.put("referrerName", referredBy.getReferrerName());
        data.put("referredUserId", userId);
        data.put("referredName", referredBy.getReferredName());
        data.put("amount", 0);
        data.put("offerId", referredBy.getOfferId());
        data.put("requisitionNumber", requisitionNumber);
        data.put("agreementId", agreementId);
        data.put("contractStartAt", Date.from(contractStartAt));
        data.put("eligibleAt", Date.from(eligibleAt));
        data.put("createdAt", Date.from(contractStartAt));
        await(firestore.collection(REWARDS).document(rewardId).create(data),
                "Error creating reward " + rewardId);
    }

    @Override
    public void updateContratado(String rewardId, String agreementId, Instant contractStartAt, Instant eligibleAt) {
        await(firestore.collection(REWARDS).document(rewardId).update(
                "status", ReferralReward.CONTRATADO,
                "agreementId", agreementId,
                "contractStartAt", Date.from(contractStartAt),
                "eligibleAt", Date.from(eligibleAt)),
                "Error updating reward " + rewardId);
    }

    @Override
    public void markNoAplica(String rewardId, Instant at) {
        await(firestore.collection(REWARDS).document(rewardId).update(
                "status", ReferralReward.NO_APLICA,
                "noAplicaAt", Date.from(at)),
                "Error marking reward " + rewardId);
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private <T> T await(ApiFuture<T> future, String errorMessage) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(errorMessage, e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(errorMessage, e);
        }
    }
}
