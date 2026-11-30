package com.ladysparks.ttaenggrang.domain.stock.repository;

import com.ladysparks.ttaenggrang.domain.stock.entity.Stock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 재고 차감 UPDATE가 동시 요청에서도 재고를 음수로 만들지 않는지 실제 MySQL로 확인한다. (Docker 필요)
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // 스레드마다 실제 트랜잭션을 따로 쓰기 위해 테스트 트랜잭션을 끈다
class StockRepositoryConcurrencyTest {

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.MySQLDialect");
    }

    @Autowired
    StockRepository stockRepository;
    @Autowired
    PlatformTransactionManager txManager;

    @Test
    @DisplayName("재고 10개에 30명이 동시에 1주씩 사면 정확히 10명만 성공하고 재고는 0이 된다")
    void concurrentBuyNeverOversells() throws Exception {
        Stock stock = stockRepository.save(Stock.builder()
                .name("테스트주식").price_per(1000).total_qty(10).remain_qty(10).build());
        Long stockId = stock.getId();

        int buyers = 30;
        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        CountDownLatch ready = new CountDownLatch(buyers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        TransactionTemplate tx = new TransactionTemplate(txManager);

        for (int i = 0; i < buyers; i++) {
            pool.submit(() -> {
                ready.countDown();
                start.await();
                Integer updated = tx.execute(status -> stockRepository.decreaseRemainQty(stockId, 1));
                if (updated != null && updated == 1) {
                    success.incrementAndGet();
                }
                return null;
            });
        }
        ready.await();
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        assertThat(success.get()).isEqualTo(10);
        assertThat(stockRepository.findById(stockId).orElseThrow().getRemain_qty()).isZero();
    }

    @Test
    @DisplayName("가격 갱신은 재고를 건드리지 않는다")
    void priceUpdateKeepsRemainQty() {
        Stock stock = stockRepository.save(Stock.builder()
                .name("가격주식").price_per(1000).total_qty(10).remain_qty(7).build());
        TransactionTemplate tx = new TransactionTemplate(txManager);

        tx.executeWithoutResult(status ->
                stockRepository.updatePrice(stock.getId(), 1100, 10, java.time.LocalDateTime.now()));

        Stock reloaded = stockRepository.findById(stock.getId()).orElseThrow();
        assertThat(reloaded.getPrice_per()).isEqualTo(1100);
        assertThat(reloaded.getRemain_qty()).isEqualTo(7);
    }
}
