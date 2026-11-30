package com.ladysparks.ttaenggrang.domain.stock.scheduler;

import com.ladysparks.ttaenggrang.domain.stock.service.StockMarketBatchService;
import com.ladysparks.ttaenggrang.global.redis.RedisLockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
//@Profile("prod")  // 운영 환경에서만 스케줄러 실행
public class StockMarketScheduler {

    private final StockMarketBatchService stockMarketService;
    private final RedisLockService redisLockService;

    static final String MARKET_OPEN_LOCK = "stockMarket:open";
    static final String MARKET_CLOSE_LOCK = "stockMarket:close";

    // 평일 09:00 자동 개장 (Redis Lock 적용)
    @Scheduled(cron = "${scheduling.stock-market.open}", zone = "Asia/Seoul")
    public void autoMarketOpen() {
        runWithLock(MARKET_OPEN_LOCK, "09:00 주식시장 자동 개장", stockMarketService::autoMarketOpen);
    }

    // 평일 17:00 자동 폐장 (Redis Lock 적용)
    @Scheduled(cron = "${scheduling.stock-market.close}", zone = "Asia/Seoul")
    public void autoMarketClose() {
        runWithLock(MARKET_CLOSE_LOCK, "17:00 주식시장 자동 폐장", stockMarketService::autoMarketClose);
    }

    /**
     * 락을 잡은 실행만 작업을 수행하고, 끝나면 내 토큰으로만 락을 해제한다.
     * 락을 못 잡았을 때는 조용히 넘어가지 않고 로그를 남겨, 갱신이 누락된 날을 확인할 수 있게 한다.
     */
    void runWithLock(String lockKey, String jobName, Runnable job) {
        Optional<String> token = redisLockService.tryLock(lockKey);

        if (token.isEmpty()) {
            log.warn("[{}] 락을 얻지 못해 이번 실행을 건너뜁니다. 다른 작업이 실행 중이어야 정상입니다. key={}", jobName, lockKey);
            return;
        }

        try {
            log.info("[{}] 시작", jobName);
            job.run();
            log.info("[{}] 완료", jobName);
        } finally {
            redisLockService.releaseLock(lockKey, token.get());
        }
    }
}
