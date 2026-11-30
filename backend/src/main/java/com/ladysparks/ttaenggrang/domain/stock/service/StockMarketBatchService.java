package com.ladysparks.ttaenggrang.domain.stock.service;

import com.ladysparks.ttaenggrang.domain.teacher.dto.TeacherResponseDTO;
import com.ladysparks.ttaenggrang.domain.teacher.service.TeacherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 모든 교사의 시장을 개장/폐장하는 일괄 작업.
 *
 * 교사별 처리를 StockMarketStatusService(별도 빈)에 맡기는 이유:
 * 같은 클래스 안에서 메서드를 부르면 Spring 프록시를 거치지 않아 @Transactional이 적용되지 않는다.
 * 별도 빈을 거치면 교사마다 트랜잭션이 따로 열리고, 한 교사의 실패가 다른 교사의 갱신을 되돌리지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockMarketBatchService {

    private final TeacherService teacherService;
    private final StockMarketStatusService stockMarketStatusService;

    // 평일 09:00 자동 개장
    public BatchResult autoMarketOpen() {
        return runForEachTeacher("개장", stockMarketStatusService::openMarketForTeacher);
    }

    // 평일 17:00 자동 폐장
    public BatchResult autoMarketClose() {
        return runForEachTeacher("폐장", stockMarketStatusService::closeMarketForTeacher);
    }

    private BatchResult runForEachTeacher(String jobName, Consumer<Long> perTeacherJob) {
        List<TeacherResponseDTO> teachers = teacherService.findAllTeachers();
        List<Long> failedTeacherIds = new ArrayList<>();

        for (TeacherResponseDTO teacher : teachers) {
            Long teacherId = teacher.getId();
            try {
                perTeacherJob.accept(teacherId);
            } catch (Exception e) {
                failedTeacherIds.add(teacherId);
                log.error("[{}] 교사 {} 처리 실패. 다른 교사 처리는 계속합니다.", jobName, teacherId, e);
            }
        }

        BatchResult result = new BatchResult(teachers.size(), failedTeacherIds);
        if (result.failedTeacherIds().isEmpty()) {
            log.info("[{}] 전체 교사 {}명 처리 성공", jobName, result.total());
        } else {
            log.error("[{}] 교사 {}명 중 {}명 실패: {}", jobName, result.total(), result.failedTeacherIds().size(), result.failedTeacherIds());
        }
        return result;
    }

    public record BatchResult(int total, List<Long> failedTeacherIds) {
        public int successCount() {
            return total - failedTeacherIds.size();
        }
    }
}
