package com.ticketbooking.payment.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class MockPaymentGateway implements PaymentGateway {

    private record MockTransaction(
            String idempotencyKey,
            String gatewayRef,
            BigDecimal amount,
            GatewayStatus status,
            AtomicBoolean failFirstRefund
    ) {
    }

    private final long slowDelayMs;
    private final ConcurrentHashMap<String, MockTransaction> transactionsByKey = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, MockTransaction> transactionsByGatewayRef = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, GatewayRefundResult> refundsByKey = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> refundKeyByGatewayRef = new ConcurrentHashMap<>();
    private final AtomicInteger chargeInvocationCount = new AtomicInteger();
    private final AtomicInteger uniqueRefundCount = new AtomicInteger();

    public MockPaymentGateway(@Value("${app.payment.mock.slow-delay-ms:3000}") long slowDelayMs) {
        this.slowDelayMs = slowDelayMs;
    }

    @Override
    public GatewayChargeResult charge(String idempotencyKey, BigDecimal amount, String provider, String testScenario) {
        chargeInvocationCount.incrementAndGet();

        MockTransaction existing = transactionsByKey.get(idempotencyKey);
        if (existing != null) {
            return new GatewayChargeResult(existing.status(), existing.gatewayRef(), "Idempotent gateway replay");
        }

        String scenario = testScenario == null ? "SUCCESS" : testScenario.trim().toUpperCase(Locale.ROOT);
        if (scenario.isEmpty()) {
            scenario = "SUCCESS";
        }

        if ("SLOW_SUCCESS".equals(scenario)) {
            try {
                Thread.sleep(slowDelayMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted during simulated slow payment", ex);
            }
        }

        if ("DECLINE".equals(scenario)) {
            MockTransaction declined = new MockTransaction(
                    idempotencyKey, null, amount, GatewayStatus.FAILED, new AtomicBoolean(false));
            transactionsByKey.putIfAbsent(idempotencyKey, declined);
            return new GatewayChargeResult(GatewayStatus.FAILED, null, "Payment declined by mock gateway");
        }

        String gatewayRef = "MOCK-TXN-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
        boolean failRefundOnce = "REFUND_FAIL_ONCE".equals(scenario);
        MockTransaction txn = new MockTransaction(
                idempotencyKey, gatewayRef, amount, GatewayStatus.SUCCESS, new AtomicBoolean(failRefundOnce));
        transactionsByKey.put(idempotencyKey, txn);
        transactionsByGatewayRef.put(gatewayRef, txn);

        if ("CRASH_AFTER_CHARGE".equals(scenario)) {
            throw new IllegalStateException("Simulated gateway crash after deducting funds");
        }

        return new GatewayChargeResult(GatewayStatus.SUCCESS, gatewayRef, "Payment succeeded");
    }

    @Override
    public GatewayRefundResult refund(String gatewayRef, String refundIdempotencyKey, BigDecimal amount) {
        GatewayRefundResult existing = refundsByKey.get(refundIdempotencyKey);
        if (existing != null) {
            return existing;
        }

        MockTransaction txn = transactionsByGatewayRef.get(gatewayRef);
        if (txn != null && txn.failFirstRefund().compareAndSet(true, false)) {
            throw new IllegalStateException("Simulated transient refund failure for gatewayRef=" + gatewayRef);
        }

        String previousRefundKey = refundKeyByGatewayRef.putIfAbsent(gatewayRef, refundIdempotencyKey);
        if (previousRefundKey != null && !previousRefundKey.equals(refundIdempotencyKey)) {
            throw new IllegalStateException("Double refund attempted for gatewayRef=" + gatewayRef
                    + " with new key=" + refundIdempotencyKey + " (existing=" + previousRefundKey + ")");
        }

        GatewayRefundResult created = refundsByKey.computeIfAbsent(refundIdempotencyKey, key -> {
            uniqueRefundCount.incrementAndGet();
            String refundRef = "MOCK-REFUND-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
            return new GatewayRefundResult(true, refundRef, "Refund processed");
        });
        return created;
    }

    @Override
    public GatewayStatusResult getStatus(String idempotencyKey) {
        MockTransaction txn = transactionsByKey.get(idempotencyKey);
        if (txn == null) {
            return new GatewayStatusResult(GatewayStatus.NOT_FOUND, null);
        }
        return new GatewayStatusResult(txn.status(), txn.gatewayRef());
    }

    public int getChargeInvocationCount() {
        return chargeInvocationCount.get();
    }

    public int getUniqueRefundCount() {
        return uniqueRefundCount.get();
    }

    public void reset() {
        transactionsByKey.clear();
        transactionsByGatewayRef.clear();
        refundsByKey.clear();
        refundKeyByGatewayRef.clear();
        chargeInvocationCount.set(0);
        uniqueRefundCount.set(0);
    }
}
