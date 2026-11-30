package com.ladysparks.ttaenggrang.domain.stock.service;

import com.ladysparks.ttaenggrang.domain.teacher.dto.TeacherResponseDTO;
import com.ladysparks.ttaenggrang.domain.teacher.service.TeacherService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StockMarketBatchServiceTest {

    @Mock
    TeacherService teacherService;
    @Mock
    StockMarketStatusService statusService;
    @InjectMocks
    StockMarketBatchService batchService;

    private TeacherResponseDTO teacher(long id) {
        TeacherResponseDTO dto = new TeacherResponseDTO();
        dto.setId(id);
        return dto;
    }

    @Test
    @DisplayName("한 교사의 개장 처리가 실패해도 나머지 교사는 계속 처리한다")
    void failureOfOneTeacherDoesNotStopOthers() {
        when(teacherService.findAllTeachers()).thenReturn(List.of(teacher(1), teacher(2), teacher(3)));
        lenient().doThrow(new IllegalStateException("교사 2 데이터 오류")).when(statusService).openMarketForTeacher(2L);

        StockMarketBatchService.BatchResult result = batchService.autoMarketOpen();

        verify(statusService).openMarketForTeacher(1L);
        verify(statusService).openMarketForTeacher(2L);
        verify(statusService).openMarketForTeacher(3L);
        assertThat(result.total()).isEqualTo(3);
        assertThat(result.failedTeacherIds()).containsExactly(2L);
        assertThat(result.successCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("모두 성공하면 실패 목록이 비어 있다")
    void allSucceed() {
        when(teacherService.findAllTeachers()).thenReturn(List.of(teacher(1), teacher(2)));

        StockMarketBatchService.BatchResult result = batchService.autoMarketClose();

        assertThat(result.failedTeacherIds()).isEmpty();
        assertThat(result.successCount()).isEqualTo(2);
    }
}
