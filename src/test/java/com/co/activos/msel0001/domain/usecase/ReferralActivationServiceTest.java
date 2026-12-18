package com.co.activos.msel0001.domain.usecase;

import com.co.activos.msel0001.domain.model.reclutador.referral.ReferralReward;
import com.co.activos.msel0001.domain.model.reclutador.referral.ReferredBy;
import com.co.activos.msel0001.domain.model.reclutador.referral.gateway.ReferralGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReferralActivationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant IN_30 = Instant.parse("2026-12-31T10:00:00Z");

    @Mock
    private ReferralGateway gateway;

    private ReferralActivationService service;
    private final ReferredBy referredBy = ReferredBy.builder().referrerId("boss").referrerName("Boss").build();

    @BeforeEach
    void setUp() {
        service = new ReferralActivationService(gateway, true, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static ReferralReward reward(String status, String agreementId, Instant eligibleAt) {
        return ReferralReward.builder().id("hire_u1_R9").status(status).agreementId(agreementId)
                .eligibleAt(eligibleAt).build();
    }

    @Test
    @DisplayName("flag off does nothing")
    void disabled_does_nothing() {
        new ReferralActivationService(gateway, false, Clock.fixed(NOW, ZoneOffset.UTC))
                .onAgreementActive("u1", "a1", "R9");
        new ReferralActivationService(gateway, false, Clock.fixed(NOW, ZoneOffset.UTC))
                .onAgreementNotActive("u1", "a1");
        verifyNoInteractions(gateway);
    }

    @Test
    @DisplayName("user without referredBy gets no reward")
    void no_referrer_no_reward() {
        when(gateway.findReferredBy("u1")).thenReturn(Optional.empty());
        service.onAgreementActive("u1", "a1", "R9");
        verify(gateway, never()).createContratado(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("creates CONTRATADO with default 30 days and backend compatible id")
    void creates_contratado_with_default_hold() {
        when(gateway.findReferredBy("u1")).thenReturn(Optional.of(referredBy));
        when(gateway.findHireHoldDays()).thenReturn(Optional.empty());
        when(gateway.findHireRewardsByReferredUser("u1")).thenReturn(Collections.emptyList());

        service.onAgreementActive("u1", "a1", "R 9/x");

        verify(gateway).createContratado("hire_u1_R9x", referredBy, "u1", "R 9/x", "a1", NOW, IN_30);
    }

    @Test
    @DisplayName("uses configured hold days and falls back to agreement id without requisition")
    void uses_configured_hold_days() {
        when(gateway.findReferredBy("u1")).thenReturn(Optional.of(referredBy));
        when(gateway.findHireHoldDays()).thenReturn(Optional.of(10));
        when(gateway.findHireRewardsByReferredUser("u1")).thenReturn(Collections.emptyList());

        service.onAgreementActive("u1", "a1", null);

        verify(gateway).createContratado("hire_u1_a1", referredBy, "u1", null, "a1", NOW,
                Instant.parse("2026-12-11T10:00:00Z"));
    }

    @Test
    @DisplayName("refreshes a reward still in CONTRATADO without agreement recorded")
    void refreshes_contratado_reward() {
        when(gateway.findReferredBy("u1")).thenReturn(Optional.of(referredBy));
        when(gateway.findHireHoldDays()).thenReturn(Optional.empty());
        when(gateway.findHireRewardsByReferredUser("u1"))
                .thenReturn(Collections.singletonList(reward("CONTRATADO", null, null)));

        service.onAgreementActive("u1", "a1", "R9");

        verify(gateway).updateContratado("hire_u1_R9", "a1", NOW, IN_30);
        verify(gateway, never()).createContratado(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("is idempotent when the same agreement is already recorded")
    void idempotent_on_same_agreement() {
        when(gateway.findReferredBy("u1")).thenReturn(Optional.of(referredBy));
        when(gateway.findHireHoldDays()).thenReturn(Optional.empty());
        when(gateway.findHireRewardsByReferredUser("u1"))
                .thenReturn(Collections.singletonList(reward("EN_RETENCION", "a1", IN_30)));

        service.onAgreementActive("u1", "a1", "R9");

        verify(gateway, never()).updateContratado(any(), any(), any(), any());
        verify(gateway, never()).createContratado(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("never overwrites rewards in later or legacy states")
    void never_overwrites_advanced_states() {
        for (String status : new String[]{"PRENOVEDAD_REGISTRADA", "PAGADO", "PRENOVEDAD_ANULADA", "paid",
                "rejected", "pending", "NO_APLICA"}) {
            reset(gateway);
            when(gateway.findReferredBy("u1")).thenReturn(Optional.of(referredBy));
            when(gateway.findHireHoldDays()).thenReturn(Optional.empty());
            when(gateway.findHireRewardsByReferredUser("u1"))
                    .thenReturn(Collections.singletonList(reward(status, null, null)));

            service.onAgreementActive("u1", "a1", "R9");

            verify(gateway, never()).updateContratado(any(), any(), any(), any());
            verify(gateway, never()).createContratado(any(), any(), any(), any(), any(), any(), any());
        }
    }

    @Test
    @DisplayName("marks NO_APLICA when agreement is not active before eligibleAt")
    void marks_no_aplica_before_eligible() {
        when(gateway.findHireRewardsByReferredUser("u1"))
                .thenReturn(Collections.singletonList(reward("EN_RETENCION", "a1", IN_30)));

        service.onAgreementNotActive("u1", "a1");

        verify(gateway).markNoAplica("hire_u1_R9", NOW);
    }

    @Test
    @DisplayName("does not mark NO_APLICA after eligibleAt, for another agreement or advanced states")
    void keeps_reward_in_other_cases() {
        when(gateway.findHireRewardsByReferredUser("u1")).thenReturn(java.util.Arrays.asList(
                reward("CONTRATADO", "a1", NOW.minusSeconds(1)),
                reward("CONTRATADO", "other", IN_30),
                reward("PAGADO", "a1", IN_30)));

        service.onAgreementNotActive("u1", "a1");

        verify(gateway, never()).markNoAplica(any(), any());
    }

    @Test
    @DisplayName("gateway failures are swallowed")
    void failures_do_not_propagate() {
        when(gateway.findReferredBy("u1")).thenThrow(new IllegalStateException("boom"));
        when(gateway.findHireRewardsByReferredUser("u2")).thenThrow(new IllegalStateException("boom"));

        service.onAgreementActive("u1", "a1", "R9");
        service.onAgreementNotActive("u2", "a1");
    }
}
