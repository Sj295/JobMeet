package com.jobmeet.resume;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.client.HiringRecords;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.resume.controller.ResumeController;
import com.jobmeet.resume.entity.CandidateResume;
import com.jobmeet.resume.repository.CandidateResumeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResumeControllerTest {
    private final CandidateResumeRepository repo = mock(CandidateResumeRepository.class);
    private final ResumeController controller = new ResumeController(repo, new ObjectMapper(), mock(HiringRecords.class), "http://127.0.0.1:19999");

    private MockHttpServletRequest candidate() {
        var req = new MockHttpServletRequest();
        req.addHeader("X-User-Role", "CANDIDATE");
        req.addHeader("X-User-Id", "2");
        return req;
    }

    private CandidateResume existingResume() {
        var resume = new CandidateResume();
        resume.setId(1L);
        resume.setUserId(2L);
        resume.setTargetRole("测试开发");
        resume.setRawText("测试内容");
        resume.setAiDiagnosisScore(85);
        resume.setAiDiagnosisJson("{\"score\":85}");
        when(repo.findById(1L)).thenReturn(Optional.of(resume));
        return resume;
    }

    @Test
    void unavailableAgentDoesNotOverwriteAnExistingDiagnosis() {
        var resume = existingResume();
        var ex = assertThrows(BizException.class, () -> controller.diagnose(1L, null, candidate()));
        assertEquals(50301, ex.getCode());
        assertEquals(85, resume.getAiDiagnosisScore());
        verify(repo, never()).save(any());
        verify(repo, never()).saveDiagnosis(any(), any(), anyInt(), any());
    }

    @Test
    void changingContentInvalidatesThePreviousScore() throws Exception {
        var resume = existingResume();
        var update = new ResumeController.SaveResumeRequest(1L, "TEST", "测试开发", "北京", 1, "本科",
                10, 15, List.of("Python"), "新内容", "新的测试项目");
        controller.save(update, candidate());
        assertNull(resume.getAiDiagnosisScore());
        assertNull(resume.getAiDiagnosisJson());
        verify(repo).save(resume);
    }
}
