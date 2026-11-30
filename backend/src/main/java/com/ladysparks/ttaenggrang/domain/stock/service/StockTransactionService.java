package com.ladysparks.ttaenggrang.domain.stock.service;

import com.ladysparks.ttaenggrang.domain.bank.dto.BankTransactionDTO;
import com.ladysparks.ttaenggrang.domain.bank.entity.BankTransaction.BankTransactionType;
import com.ladysparks.ttaenggrang.domain.bank.service.BankTransactionService;
import com.ladysparks.ttaenggrang.domain.stock.dto.StockDTO;
import com.ladysparks.ttaenggrang.domain.stock.dto.StockTransactionDTO;
import com.ladysparks.ttaenggrang.domain.stock.dto.StockTransactionResponseDTO;
import com.ladysparks.ttaenggrang.domain.stock.entity.Stock;
import com.ladysparks.ttaenggrang.domain.stock.entity.StockTransaction;
import com.ladysparks.ttaenggrang.domain.stock.entity.TransactionType;
import com.ladysparks.ttaenggrang.domain.stock.repository.StockRepository;
import com.ladysparks.ttaenggrang.domain.stock.repository.StockTransactionRepository;
import com.ladysparks.ttaenggrang.domain.student.entity.Student;
import com.ladysparks.ttaenggrang.domain.student.repository.StudentRepository;
import com.ladysparks.ttaenggrang.domain.teacher.dto.StudentStockTransactionDTO;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class StockTransactionService {

    private final StockRepository stockRepository;
    private final StockTransactionRepository stockTransactionRepository;
    private final StudentRepository studentRepository;
    private final BankTransactionService bankTransactionService;
    private final StockService stockService;

    // 주식 매수 로직
    @Transactional
    public StockTransactionDTO buyStock(Long stockId, int shareCount, Long studentId) {
        // 거래 가능 여부 판단
//        Long teacherId = studentService.findTeacherIdByStudentId(studentId);
//        if (!stockMarketStatusService.isMarketOpen(teacherId)) {
//            throw new IllegalArgumentException("지금은 거래 가능 시간이 아닙니다");
//        }

        // 주식 정보 가져오기
        Stock stock = stockRepository.findById(stockId)
                .orElseThrow(() -> new IllegalArgumentException("주식이 존재하지 않습니다."));

        // 학생 정보 가져오기
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new IllegalArgumentException("학생이 존재하지 않습니다."));

        // 구매 가능한 수량 확인
        if (shareCount <= 0) {
            throw new IllegalArgumentException("0 이하 수량은 매수할 수 없습니다.");
        }

        // 주식 현재 가격 가져오기
        int price_per = stock.getPrice_per();
        if (price_per <= 0) {
            throw new IllegalStateException("주식 가격이 설정되지 않았습니다.");
        }

        // 총 금액 계산
        int totalAmount = price_per * shareCount;

        log.debug("매수 요청: stockId={}, studentId={}, price={}, total={}", stockId, studentId, price_per, totalAmount);

        // 재고 차감: 확인과 차감을 DB UPDATE 한 문장으로 처리한다. (동시에 사도 재고가 음수가 되지 않는다)
        // 아래 은행 처리에서 실패하면 같은 트랜잭션이라 이 차감도 함께 취소된다.
        if (stockRepository.decreaseRemainQty(stockId, shareCount) == 0) {
            throw new IllegalArgumentException("남은 수량이 부족합니다.");
        }

        // 은행 계좌에서 금액 차감 (API 호출)
        Long bankAccountId = student.getBankAccount().getId();
        BankTransactionDTO transactionRequest = new BankTransactionDTO();
        transactionRequest.setBankAccountId(bankAccountId);
        transactionRequest.setType(BankTransactionType.STOCK_BUY);
        transactionRequest.setAmount(totalAmount);
        transactionRequest.setDescription("[주식 매수] " + stock.getName());

        BankTransactionDTO bankTransactionDTO = bankTransactionService.addBankTransaction(transactionRequest);

        // 은행 서비스에서 받은 최종 잔액 확인
        int balanceAfter = bankTransactionDTO.getBalanceAfter();
        log.debug("주식 매수 완료, 남은 잔액: {}", balanceAfter);

        // 학생이 현재 보유한 해당 주식 수량 조회
        Integer owned_qty = stockTransactionRepository.findTotalSharesByStudentAndStock(studentId, stockId.intValue(), TransactionType.BUY);
        if (owned_qty == null) {
            owned_qty = 0; // 처음 구매라면 0으로 설정
        }

        // 기존 보유량 + 새로 매수한 수량
        int updatedOwnedQty = owned_qty + shareCount;

        // 새로운 매수 거래 생성
        StockTransaction transaction = new StockTransaction();
        transaction.setStock(stock);
        transaction.setStudent(student);
        transaction.setShare_count(shareCount);
        transaction.setTransactionType(TransactionType.BUY);
        transaction.setTransactionDate(new Timestamp(System.currentTimeMillis()));  //날짜
        transaction.setOwned_qty(updatedOwnedQty); // 기존 보유량 + 새로 매수한 수량
        transaction.setTotal_amt(totalAmount);
        transaction.setPurchase_prc(price_per); // 현재 가격을 그대로 저장

        stockTransactionRepository.save(transaction);

        return StockTransactionDTO.fromEntity(transaction, updatedOwnedQty);
    }

    // 주식 매도 로직
    @Transactional
    public StockTransactionDTO sellStock(Long stockId, int shareCount, Long studentId) {
        // 거래 가능 여부 판단
//        Long teacherId = studentService.findTeacherIdByStudentId(studentId);
//        if (!stockMarketStatusService.isMarketOpen(teacherId)) {
//            throw new IllegalArgumentException("지금은 거래 가능 시간이 아닙니다");
//        }

        // 주식 정보 가져오기
        Stock stock = stockRepository.findById(stockId)
                .orElseThrow(() -> new IllegalArgumentException("주식이 존재하지 않습니다."));

        // 학생 정보 가져오기
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new IllegalArgumentException("학생이 존재하지 않습니다."));

        // 매도 가능한 수량 확인
        if (shareCount <= 0) {
            throw new IllegalArgumentException("0 이하 수량은 매도할 수 없습니다.");
        }

        // 학생의 총 매수량(BUY)과 총 매도량(SELL) 조회
        Integer totalBought = stockTransactionRepository.findTotalSharesByStudentAndStock(studentId, stockId.intValue(), TransactionType.BUY);
        Integer totalSold = stockTransactionRepository.findTotalSharesByStudentAndStock(studentId, stockId.intValue(), TransactionType.SELL);

        // NULL 방지 처리
        totalBought = (totalBought == null) ? 0 : totalBought;
        totalSold = (totalSold == null) ? 0 : totalSold;

        // 현재 보유량 = 총 매수량 - 총 매도량
        int owned_qty = totalBought - totalSold;

        log.debug("매도 전 보유량: bought={}, sold={}, owned={}", totalBought, totalSold, owned_qty);

        // 보유량보다 더 많이 매도하려는 경우 예외 발생
        if (owned_qty < shareCount) {
            throw new IllegalArgumentException("보유한 주식 수량이 부족합니다.");
        }

        // 주식 현재 가격 가져오기
        int price_per = stock.getPrice_per();
        if (price_per <= 0) {
            throw new IllegalStateException("주식 가격이 설정되지 않았습니다.");
        }

        // 총 매도 금액 계산
        int totalAmount = price_per * shareCount;

        log.debug("매도 요청: stockId={}, studentId={}, price={}, total={}", stockId, studentId, price_per, totalAmount);

        // 은행 계좌에서 금액 차감 (API 호출)
        Long bankAccountId = student.getBankAccount().getId();
        BankTransactionDTO transactionRequest = new BankTransactionDTO();
        transactionRequest.setBankAccountId(bankAccountId);
        transactionRequest.setType(BankTransactionType.STOCK_SELL);
        transactionRequest.setAmount(totalAmount);
        transactionRequest.setDescription("주식 매도: " + stock.getName());

        BankTransactionDTO bankTransactionDTO = bankTransactionService.addBankTransaction(transactionRequest);

        // 은행 서비스에서 받은 최종 잔액 확인
        int balanceAfter = bankTransactionDTO.getBalanceAfter();
        log.debug("주식 매도 완료, 남은 잔액: {}", balanceAfter);

        // 재고 복구: 읽고 더해 저장하지 않고 DB에서 바로 더한다.
        stockRepository.increaseRemainQty(stockId, shareCount);

        int updatedOwnedQty = owned_qty - shareCount;

        StockTransaction transaction = new StockTransaction();
        transaction.setStock(stock);
        transaction.setStudent(student);
        transaction.setShare_count(shareCount);
        transaction.setTransactionType(TransactionType.SELL); // 매도 타입
        transaction.setTransactionDate(new Timestamp(System.currentTimeMillis())); // 거래 날짜
        transaction.setOwned_qty(updatedOwnedQty); // 매도 후 남은 보유량 저장
        transaction.setTotal_amt(totalAmount);
        transaction.setPurchase_prc(price_per); // 현재 가격 저장

        // 매도 거래 저장
        stockTransactionRepository.save(transaction);

        // DTO 변환 후 반환
        return StockTransactionDTO.fromEntity(transaction, updatedOwnedQty);
    }

    // 학생의 거래 내역 조회 (매수 + 매도)
    public List<StockTransactionResponseDTO> getStudentTransactions(Long studentId) {
        // 학생 ID를 기준으로 모든 거래 내역을 조회
        List<StockTransaction> transactions = stockTransactionRepository.findByStudentId(studentId);
        return convertToTransactionDTO(transactions);  // DTO로 변환하여 반환
    }

    // StockTransaction을 TransactionDTO로 변환
    private List<StockTransactionResponseDTO> convertToTransactionDTO(List<StockTransaction> transactions) {
        List<StockTransactionResponseDTO> transactionDTOList = new ArrayList<>();
        for (StockTransaction transaction : transactions) {
            StockTransactionResponseDTO transactionDTO = new StockTransactionResponseDTO();

            // 학생 ID와 관련된 정보 설정
            transactionDTO.setStudentId(transaction.getStudent().getId());

            // 주식 관련 정보 설정 (name과 type만 가져오기)
            Stock stock = transaction.getStock();
            transactionDTO.setStockId(stock.getId());
            transactionDTO.setName(stock.getName());  // 주식명
            transactionDTO.setType(stock.getType());  // 주식 타입
            transactionDTO.setCurrentPrice(stock.getPrice_per()); // 현재 가격

            // 거래 정보 설정
            transactionDTO.setTransactionType(transaction.getTransactionType());
            transactionDTO.setShareCount(transaction.getShare_count());
            transactionDTO.setPurchasePricePerShare(transaction.getPurchase_prc());  // 1주 가격
            transactionDTO.setTransactionDate(transaction.getTransactionDate()); // 거래 날짜

            // DTO 리스트에 추가
            transactionDTOList.add(transactionDTO);
        }

        return transactionDTOList;
    }

    public List<StudentStockTransactionDTO> findStudentStockTransactionsByStudentId(Long studentId) {
        List<StockTransactionResponseDTO> stockTransactionResponseDTOList = getStudentTransactions(studentId);
        Map<Long, StudentStockTransactionDTO> stockSummaryMap = new HashMap<>();

        for (StockTransactionResponseDTO transaction : stockTransactionResponseDTOList) {
            StockDTO stockDTO = stockService.findStock(transaction.getStockId()).orElseGet(StockDTO::new);
            Long stockId = transaction.getStockId();

            StudentStockTransactionDTO stockSummary = stockSummaryMap.getOrDefault(stockId,
                    StudentStockTransactionDTO.builder()
                            .stockId(stockId)
                            .stockName(stockDTO.getName())
                            .quantity(0)
                            .currentTotalPrice(0)
                            .purchasePrice(0)
                            .priceChangeRate(0)
                            .build()
            );

            int prevQuantity = stockSummary.getQuantity();
            int prevTotalPurchasePrice = stockSummary.getPurchasePrice() * prevQuantity;

            // 매수 (BUY) 처리
            if (transaction.getTransactionType() == TransactionType.BUY) {
                int newQuantity = prevQuantity + transaction.getShareCount();
                int totalPurchasePrice = prevTotalPurchasePrice + (transaction.getPurchasePricePerShare() * transaction.getShareCount());
                int newAveragePurchasePrice = (newQuantity > 0) ? totalPurchasePrice / newQuantity : 0;

                stockSummary.setPurchasePrice(newAveragePurchasePrice);
                stockSummary.setQuantity(newQuantity);
            }

            // 매도 (SELL) 처리
            else if (transaction.getTransactionType() == TransactionType.SELL) {
                int newQuantity = prevQuantity - transaction.getShareCount();
                stockSummary.setQuantity(Math.max(newQuantity, 0)); // 음수가 되지 않도록 조정
            }

            // 현재 총 평가 금액 = 현재 주가 * 보유 수량
            int currentPrice = stockDTO.getPricePerShare();
            stockSummary.setCurrentTotalPrice(stockSummary.getQuantity() > 0 ? currentPrice * stockSummary.getQuantity() : 0);

            // 변동률 계산
            if (stockSummary.getPurchasePrice() == 0 || stockSummary.getQuantity() == 0) {
                stockSummary.setPriceChangeRate(0);
            } else {
                int priceChangeRate = Math.round(((float) (currentPrice - stockSummary.getPurchasePrice()) / stockSummary.getPurchasePrice()) * 100);
                stockSummary.setPriceChangeRate(priceChangeRate);
            }

            stockSummaryMap.put(stockId, stockSummary);
        }

        return new ArrayList<>(stockSummaryMap.values());
    }

    public int getTotalBuyVolume(Long stockId, LocalDateTime startOfDay, LocalDateTime endOfDay) {
        return stockTransactionRepository.getTotalBuyVolume(stockId, startOfDay, endOfDay);
    }

    public int getTotalSellVolume(Long id, LocalDateTime startOfDay, LocalDateTime endOfDay) {
        return stockTransactionRepository.getTotalSellVolume(id, startOfDay, endOfDay);
    }

}