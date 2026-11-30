package com.ladysparks.ttaenggrang.global.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis 기반 단일 실행 락.
 *
 * - 락 값에 실행마다 다른 토큰(UUID)을 저장한다.
 * - 해제할 때는 "값이 내 토큰일 때만" 삭제한다. (확인과 삭제를 Lua 스크립트 하나로 처리해 원자적으로 실행)
 *   → 내 락이 만료되어 다른 작업이 새로 잡은 락을, 늦게 끝난 내 작업이 지우는 일을 막는다.
 * - 만료 시간(TTL)을 두어, 작업이 중간에 죽어도 락이 영원히 남지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisLockService {

    public static final Duration DEFAULT_TTL = Duration.ofMinutes(5);
    public static final int DEFAULT_ATTEMPTS = 3;
    public static final long DEFAULT_RETRY_INTERVAL_MS = 200;

    // 값이 내 토큰이면 삭제(1), 아니면 아무것도 하지 않음(0)
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;

    /**
     * 기본 설정(만료 5분, 3회 시도, 200ms 간격)으로 락 획득을 시도한다.
     *
     * @return 획득에 성공하면 해제 때 쓸 토큰, 실패하면 빈 값
     */
    public Optional<String> tryLock(String key) {
        return tryLock(key, DEFAULT_TTL, DEFAULT_ATTEMPTS, DEFAULT_RETRY_INTERVAL_MS);
    }

    public Optional<String> tryLock(String key, Duration ttl, int attempts, long retryIntervalMs) {
        String token = UUID.randomUUID().toString();

        for (int attempt = 1; attempt <= attempts; attempt++) {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, token, ttl);
            if (Boolean.TRUE.equals(acquired)) {
                log.info("Redis Lock 획득: key={}, attempt={}", key, attempt);
                return Optional.of(token);
            }

            if (attempt < attempts) {
                try {
                    Thread.sleep(retryIntervalMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("Redis Lock 대기 중 인터럽트: key={}", key);
                    return Optional.empty();
                }
            }
        }

        log.warn("Redis Lock 획득 실패(다른 작업이 점유 중): key={}, attempts={}", key, attempts);
        return Optional.empty();
    }

    /**
     * 내 토큰으로 잡은 락일 때만 해제한다.
     *
     * @return 실제로 삭제했으면 true. 이미 만료되었거나 다른 작업이 잡은 락이면 false
     */
    public boolean releaseLock(String key, String token) {
        Long deleted = redisTemplate.execute(RELEASE_SCRIPT, Collections.singletonList(key), token);
        boolean released = Long.valueOf(1L).equals(deleted);

        if (released) {
            log.info("Redis Lock 해제: key={}", key);
        } else {
            log.warn("Redis Lock 해제 건너뜀(이미 만료되었거나 다른 작업의 락): key={}", key);
        }
        return released;
    }
}
