package com.co.activos.msel0001.domain.model.reclutador.referral;

import lombok.Builder;
import lombok.Value;

/** Who referred a user (Users.referredBy). */
@Value
@Builder(toBuilder = true)
public class ReferredBy {
    String referrerId;
    String referrerName;
    String offerId;
    String referredName;
}
