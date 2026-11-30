package com.ladysparks.ttaenggrang.domain.stock.scheduler;

import com.ladysparks.ttaenggrang.domain.stock.service.StockMarketBatchService;
import com.ladysparks.ttaenggrang.global.redis.RedisLockService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StockMarketSchedulerTest {

    @Mock
    StockMarketBatchService batchService;
    @Mock
    RedisLockService lockService;
    @InjectMocks
    StockMarketScheduler scheduler;

    @Test
    @DisplayName("락을 잡으면 작업을 실행하고, 같은 토큰으로 락을 해제한다")
    void runsJobAndReleasesWithSameToken() {
        when(lockService.tryLock("k")).thenReturn(Optional.of("token-1"));
        AtomicBoolean ran = new AtomicBoolean(false);

        scheduler.runWithLock("k", "job", () -> ran.set(true));

        assertThat(ran).isTrue();
        verify(lockService).releaseLock("k", "token-1");
    }

    @Test
    @DisplayName("락을 못 잡으면 작업을 실행하지 않고 해제도 하지 않는다")
    void skipsJobWhenLockNotAcquired() {
        when(lockService.tryLock("k")).thenReturn(Optional.empty());
        AtomicBoolean ran = new AtomicBoolean(false);

        scheduler.runWithLock("k", "job", () -> ran.set(true));

        assertThat(ran).isFalse();
        verify(lockService, never()).releaseLock(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("작업이 예외로 끝나도 락은 해제된다")
    void releasesLockWhenJobThrows() {
        when(lockService.tryLock("k")).thenReturn(Optional.of("token-1"));

        assertThatThrownBy(() -> scheduler.runWithLock("k", "job", () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        verify(lockService).releaseLock("k", "token-1");
    }
}
