package com.ladysparks.ttaenggrang.domain.stock.repository;

import com.ladysparks.ttaenggrang.domain.stock.category.Category;
import com.ladysparks.ttaenggrang.domain.stock.entity.Stock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface StockRepository extends JpaRepository<Stock, Long> {

    boolean existsByName(String name);

//    // 현재 주식 평가액 조회
//    @Query("SELECT COALESCE(SUM(st.owned_qty * s.price_per), 0) FROM StockTransaction st " +
//            "JOIN Stock s ON st.stock.id = s.id " +
//            "WHERE st.student.id = :studentId")
//    int getCurrentStockEvaluation(@Param("studentId") Long studentId);
//
//    // 지난주 주식 평가액 조회
//    @Query("SELECT COALESCE(SUM(st.owned_qty * s.price_per), 0) FROM StockTransaction st " +
//            "JOIN Stock s ON st.stock.id = s.id " +
//            "WHERE st.student.id = :studentId " +
//            "AND st.transactionDate BETWEEN :startDate AND :endDate")
//    int getLastWeekStockEvaluation(@Param("studentId") Long studentId,
//                                   @Param("startDate") LocalDateTime startDate,
//                                   @Param("endDate") LocalDateTime endDate);

    @Query("SELECT COALESCE(SUM(s.price_per * st.owned_qty), 0) FROM Stock s " +
            "JOIN StockTransaction st ON s.id = st.stock.id " +
            "WHERE st.student.id = :studentId AND st.transactionDate BETWEEN :startDate AND :endDate")
    Optional<Integer> getStockEvaluationByDate(@Param("studentId") Long studentId,
                                               @Param("startDate") LocalDateTime startDate,
                                               @Param("endDate") LocalDateTime endDate);

    // 모든 StockDTO 리스트를 가져오는 메소드 (DTO 변환)
//    List<StockDTO> findAllDTO();

    // 주식 이름(name)으로 주식 조회
    Optional<Stock> findByName(String name);

    List<Stock> findAllByTeacher_Id(Long teacherId);

    List<Stock> findByTeacherId(Long teacherId);
    List<Stock> findAllByEtf_Id(Long etfId); // ETF에 포함된 목록 조회

    /**
     * 재고 차감. 확인과 차감을 UPDATE 한 문장으로 처리해, 동시에 요청이 와도 재고가 음수가 되지 않는다.
     * 반환값은 변경된 행 수: 1이면 성공, 0이면 재고 부족(또는 없는 주식).
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Stock s SET s.remain_qty = s.remain_qty - :qty WHERE s.id = :id AND s.remain_qty >= :qty")
    int decreaseRemainQty(@Param("id") Long id, @Param("qty") int qty);

    /** 재고 복구(매도). 읽고 더해서 저장하는 대신 DB에서 바로 더해, 동시 요청의 갱신이 서로 덮어쓰이지 않게 한다. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Stock s SET s.remain_qty = s.remain_qty + :qty WHERE s.id = :id")
    int increaseRemainQty(@Param("id") Long id, @Param("qty") int qty);

    /**
     * 가격 갱신 전용 UPDATE. 엔티티 전체를 save하면 읽은 시점의 재고(remain_qty) 등 다른 컬럼까지 덮어쓰므로
     * 바뀌는 컬럼만 직접 갱신한다.
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Stock s SET s.price_per = :price, s.changeRate = :changeRate, s.priceChangeTime = :changedAt WHERE s.id = :id")
    int updatePrice(@Param("id") Long id, @Param("price") int price,
                    @Param("changeRate") Integer changeRate, @Param("changedAt") LocalDateTime changedAt);

}
