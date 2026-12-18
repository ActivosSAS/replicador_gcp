package com.co.activos.msel0001.domain.model.reclutador.referral;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;

/** Minimal view of a ReferralRewards document needed by the activation flow. */
@Value
@Builder(toBuilder = true)
public class ReferralReward {
    public static final String CONTRATADO = "CONTRATADO";
    public static final String EN_RETENCION = "EN_RETENCION";
    public static final String NO_APLICA = "NO_APLICA";

    String id;
    String status;
    String agreementId;
    Instant eligibleAt;

    /** Only rewards still in the holding period may be touched by the replicator. */
    public boolean isMutableByReplicator() {
        return CONTRATADO.equals(status) || EN_RETENCION.equals(status);
    }
}
