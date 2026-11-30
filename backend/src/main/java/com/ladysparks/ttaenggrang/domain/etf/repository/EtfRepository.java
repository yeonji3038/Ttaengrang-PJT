package com.ladysparks.ttaenggrang.domain.etf.repository;

import com.ladysparks.ttaenggrang.domain.etf.entity.Etf;
import com.ladysparks.ttaenggrang.domain.stock.entity.Stock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface EtfRepository extends JpaRepository<Etf, Long>{
    boolean existsByName(String name);

    // 이번주 ETF 평가액 조회
    // SUM(보유량 * 현재 ETF 가격)
//    @Query("SELECT COALESCE(SUM(et.owned_qty * e.price_per), 0) FROM EtfTransaction et " +
//            "JOIN Etf e ON et.etf.id = e.id " +
//            "WHERE et.student.id = :studentId")
//    int getCurrentEtfEvaluation(@Param("studentId") Long studentId);
//
//
//    // 지난주 ETF 평가액 조회
//    @Query("SELECT COALESCE(SUM(et.owned_qty * e.price_per), 0) FROM EtfTransaction et " +
//            "JOIN Etf e ON et.etf.id = e.id " +
//            "WHERE et.student.id = :studentId " +
//            "AND et.trans_date BETWEEN :startDate AND :endDate")
//    int getLastWeekEtfEvaluation(@Param("studentId") Long studentId,
//                                 @Param("startDate") LocalDateTime startDate,
//                                 @Param("endDate") LocalDateTime endDate);

    @Query("SELECT COALESCE(SUM(e.price_per * et.owned_qty), 0) FROM Etf e " +
            "JOIN EtfTransaction et ON e.id = et.etf.id " +
            "WHERE et.student.id = :studentId AND et.transDate BETWEEN :startDate AND :endDate")
    Optional<Integer> getEtfEvaluationByDate(@Param("studentId") Long studentId,
                                             @Param("startDate") LocalDateTime startDate,
                                             @Param("endDate") LocalDateTime endDate);

    // 주식 이름(name)으로 주식 조회
    Optional<Etf> findByName(String name);

    List<Etf> findAllByTeacher_Id(Long teacherId);

    List<Etf> findByTeacherId(Long teacherId);

    /** 재고 차감: 확인과 차감을 UPDATE 한 문장으로 처리한다. 1이면 성공, 0이면 재고 부족. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Etf e SET e.remain_qty = e.remain_qty - :qty WHERE e.id = :id AND e.remain_qty >= :qty")
    int decreaseRemainQty(@Param("id") Long id, @Param("qty") int qty);

    /** 재고 복구(매도). */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Etf e SET e.remain_qty = e.remain_qty + :qty WHERE e.id = :id")
    int increaseRemainQty(@Param("id") Long id, @Param("qty") int qty);

    /** 가격 갱신 전용 UPDATE. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Etf e SET e.price_per = :price, e.changeRate = :changeRate, e.priceChangeTime = :changedAt WHERE e.id = :id")
    int updatePrice(@Param("id") Long id, @Param("price") int price,
                    @Param("changeRate") Integer changeRate, @Param("changedAt") LocalDateTime changedAt);
}
