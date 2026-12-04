package com.ticketbooking.booking.lock;

import com.ticketbooking.catalog.service.CatalogCacheKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class RedisSeatLockService {

    public enum AcquireResult {
        ACQUIRED,
        SEAT_ALREADY_LOCKED,
        ACTIVE_HOLD_EXISTS
    }

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> acquireScript;
    private final DefaultRedisScript<Long> releaseScript;

    public RedisSeatLockService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;

        this.acquireScript = new DefaultRedisScript<>();
        this.acquireScript.setLocation(new ClassPathResource("lua/acquire_seat_locks.lua"));
        this.acquireScript.setResultType(Long.class);

        this.releaseScript = new DefaultRedisScript<>();
        this.releaseScript.setLocation(new ClassPathResource("lua/release_seat_locks.lua"));
        this.releaseScript.setResultType(Long.class);
    }

    public static String userHoldKey(Long userId, Long showId) {
        return "hold:user:" + userId + ":show:" + showId;
    }

    public static String ownerToken(Long userId, String holdIdempotencyKey) {
        return userId + ":" + holdIdempotencyKey;
    }

    public AcquireResult acquireLocks(Long userId,
                                      Long showId,
                                      List<Long> sortedShowSeatIds,
                                      String holdIdempotencyKey,
                                      long ttlSeconds) {
        List<String> keys = buildKeys(userId, showId, sortedShowSeatIds);
        String token = ownerToken(userId, holdIdempotencyKey);
        Long result = redisTemplate.execute(acquireScript, keys, token, String.valueOf(ttlSeconds));
        if (result == null) {
            throw new IllegalStateException("Redis acquire_seat_locks.lua returned null");
        }
        return switch (result.intValue()) {
            case 1 -> AcquireResult.ACQUIRED;
            case 0 -> AcquireResult.SEAT_ALREADY_LOCKED;
            case -1 -> AcquireResult.ACTIVE_HOLD_EXISTS;
            default -> throw new IllegalStateException("Unexpected acquire_seat_locks.lua return code: " + result);
        };
    }

    public long releaseLocksBestEffort(Long userId,
                                       Long showId,
                                       List<Long> sortedShowSeatIds,
                                       String holdIdempotencyKey) {
        List<String> keys = buildKeys(userId, showId, sortedShowSeatIds);
        String token = ownerToken(userId, holdIdempotencyKey);
        try {
            Long released = redisTemplate.execute(releaseScript, keys, token);
            return released != null ? released : 0L;
        } catch (DataAccessException ex) {
            log.warn("Best-effort Redis lock release failed for user={} show={}: {}", userId, showId, ex.getMessage());
            return 0L;
        }
    }

    private List<String> buildKeys(Long userId, Long showId, List<Long> sortedShowSeatIds) {
        List<String> keys = new ArrayList<>(1 + sortedShowSeatIds.size());
        keys.add(userHoldKey(userId, showId));
        for (Long showSeatId : sortedShowSeatIds) {
            keys.add(CatalogCacheKeys.seatLockKey(showId, showSeatId));
        }
        return keys;
    }
}
