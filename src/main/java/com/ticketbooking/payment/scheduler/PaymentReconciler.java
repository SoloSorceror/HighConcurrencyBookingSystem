package com.ticketbooking.payment.scheduler;

import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.gateway.GatewayRefundResult;
import com.ticketbooking.payment.gateway.GatewayStatus;
import com.ticketbooking.payment.gateway.GatewayStatusResult;
import com.ticketbooking.payment.gateway.PaymentGateway;
import com.ticketbooking.payment.repository.PaymentRepository;
import com.ticketbooking.payment.service.PaymentTxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Strict Refund-Only Payment Reconciler:
 * - Never auto-confirms a booking asynchronously (zero surprise bookings).
 * - Unconditionally refunds expired INITIATED payments that succeeded on the gateway.
 * - Retries pending refunds for CANCELLED bookings whose inline refund failed.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentReconciler {

    private final PaymentRepository paymentRepository;
    private final PaymentTxService paymentTxService;
    private final PaymentGateway paymentGateway;
    private final ReconcilerProperties reconcilerProperties;
    private final Clock clock;

    // Intentionally non-transactional: gateway status/refund HTTP calls never run inside a DB transaction.
    @Scheduled(fixedDelayString = "${app.scheduling.payment-reconciler-delay-ms:120000}")
    public void reconcile() {
        reconcileStuckInitiatedPayments();
        reconcilePendingCancellationRefunds();
    }

    public void reconcileStuckInitiatedPayments() {
        Instant cutoff = Instant.now(clock).minusSeconds(reconcilerProperties.gracePeriodSeconds());
        List<Payment> stuckPayments = paymentRepository.findStuckInitiatedPayments(cutoff);

        for (Payment payment : stuckPayments) {
            try {
                GatewayStatusResult gatewayStatus = paymentGateway.getStatus(payment.getIdempotencyKey());
                if (gatewayStatus.status() == GatewayStatus.SUCCESS) {
                    String refundKey = "refund-" + payment.getId();
                    GatewayRefundResult refund = paymentGateway.refund(
                            gatewayStatus.gatewayRef(), refundKey, payment.getAmount());
                    paymentTxService.recordLateOrDuplicateRefundTx(
                            payment.getBookingId(),
                            payment.getId(),
                            gatewayStatus.gatewayRef(),
                            refund.refundRef(),
                            Instant.now(clock)
                    );
                    log.info("Reconciled stuck charged paymentId={} bookingId={} via refundRef={}",
                            payment.getId(), payment.getBookingId(), refund.refundRef());
                } else {
                    paymentTxService.markStuckPaymentFailedAndExpireBookingTx(
                            payment.getBookingId(), payment.getId(), Instant.now(clock));
                    log.info("Marked uncharged stuck paymentId={} as FAILED (gatewayStatus={})",
                            payment.getId(), gatewayStatus.status());
                }
            } catch (RuntimeException ex) {
                log.error("Failed to reconcile stuck paymentId={} bookingId={}: {}",
                        payment.getId(), payment.getBookingId(), ex.getMessage());
            }
        }
    }

    public void reconcilePendingCancellationRefunds() {
        Instant cutoff = Instant.now(clock).minusSeconds(reconcilerProperties.cancelGracePeriodSeconds());
        List<Payment> pendingRefunds = paymentRepository.findPendingCancellationRefundPayments(cutoff);

        for (Payment payment : pendingRefunds) {
            try {
                String refundKey = "refund-" + payment.getId();
                GatewayRefundResult refund = paymentGateway.refund(
                        payment.getGatewayRef(), refundKey, payment.getAmount());
                paymentTxService.completeCancellationRefundTx(
                        payment.getBookingId(),
                        payment.getId(),
                        refund.refundRef(),
                        Instant.now(clock)
                );
                log.info("Completed pending cancellation refund for paymentId={} bookingId={} refundRef={}",
                        payment.getId(), payment.getBookingId(), refund.refundRef());
            } catch (RuntimeException ex) {
                log.error("Failed to retry cancellation refund for paymentId={} bookingId={}: {}",
                        payment.getId(), payment.getBookingId(), ex.getMessage());
            }
        }
    }
}
