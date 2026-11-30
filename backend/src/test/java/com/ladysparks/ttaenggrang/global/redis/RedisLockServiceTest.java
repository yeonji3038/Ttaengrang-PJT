package com.ladysparks.ttaenggrang.global.redis;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 Redis 컨테이너로 락의 동작을 확인한다. (Docker 필요 — 없으면 이 클래스는 건너뛴다)
 */
@Testcontainers(disabledWithoutDocker = true)
class RedisLockServiceTest {

    private static final String KEY = "test:lock";

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7")).withExposedPorts(6379);

    static LettuceConnectionFactory connectionFactory;
    static StringRedisTemplate redisTemplate;
    RedisLockService lockService;

    @BeforeAll
    static void connect() {
        connectionFactory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(redis.getHost(), redis.getMappedPort(6379)));
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
    }

    @AfterAll
    static void disconnect() {
        connectionFactory.destroy();
    }

    @BeforeEach
    void setUp() {
        redisTemplate.delete(KEY);
        lockService = new RedisLockService(redisTemplate);
    }

    @Test
    @DisplayName("여러 스레드가 동시에 락을 요청해도 한 곳만 획득한다")
    void onlyOneAcquiresWhenRequestedConcurrently() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger acquired = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                ready.countDown();
                start.await();
                // 재시도 없이 1회만 시도해 "동시에 잡는 쪽은 하나"인지 확인한다.
                if (lockService.tryLock(KEY, Duration.ofSeconds(10), 1, 0).isPresent()) {
                    acquired.incrementAndGet();
                }
                return null;
            });
        }
        ready.await();
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        assertThat(acquired.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("만료 시간이 지나면 다른 작업이 락을 획득할 수 있다")
    void lockCanBeAcquiredAfterExpiry() throws Exception {
        Optional<String> first = lockService.tryLock(KEY, Duration.ofMillis(300), 1, 0);
        assertThat(first).isPresent();
        assertThat(lockService.tryLock(KEY, Duration.ofSeconds(10), 1, 0)).isEmpty();

        Thread.sleep(500); // 첫 번째 작업이 멈춰 락이 만료된 상황

        assertThat(lockService.tryLock(KEY, Duration.ofSeconds(10), 1, 0)).isPresent();
    }

    @Test
    @DisplayName("다른 작업의 토큰으로는 락이 해제되지 않는다")
    void cannotReleaseWithAnotherToken() {
        Optional<String> token = lockService.tryLock(KEY);
        assertThat(token).isPresent();

        boolean released = lockService.releaseLock(KEY, "someone-else");

        assertThat(released).isFalse();
        assertThat(redisTemplate.hasKey(KEY)).isTrue();
        assertThat(lockService.releaseLock(KEY, token.get())).isTrue();
        assertThat(redisTemplate.hasKey(KEY)).isFalse();
    }

    @Test
    @DisplayName("만료된 뒤 늦게 끝난 작업이 새로 잡힌 락을 지우지 않는다")
    void lateReleaseDoesNotDeleteNewOwnersLock() throws Exception {
        String slowToken = lockService.tryLock(KEY, Duration.ofMillis(300), 1, 0).orElseThrow();
        Thread.sleep(500); // 느린 작업의 락이 만료됨
        String newToken = lockService.tryLock(KEY, Duration.ofSeconds(10), 1, 0).orElseThrow(); // 다른 작업이 새로 획득

        boolean released = lockService.releaseLock(KEY, slowToken); // 느린 작업이 뒤늦게 끝나며 해제 시도

        assertThat(released).isFalse();
        assertThat(redisTemplate.opsForValue().get(KEY)).isEqualTo(newToken); // 새 소유자의 락은 그대로
    }

    @Test
    @DisplayName("락을 잡지 못하면 재시도 후 빈 값을 반환한다")
    void returnsEmptyAfterRetriesWhenHeld() {
        lockService.tryLock(KEY, Duration.ofSeconds(10), 1, 0);

        long begin = System.currentTimeMillis();
        Optional<String> result = lockService.tryLock(KEY, Duration.ofSeconds(10), 3, 100);
        long elapsed = System.currentTimeMillis() - begin;

        assertThat(result).isEmpty();
        assertThat(elapsed).isGreaterThanOrEqualTo(200); // 3회 시도 사이의 대기 2번
    }
}
