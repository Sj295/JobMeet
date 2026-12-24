package com.jobmeet.interview;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.interview.controller.InterviewAndOfferController;
import com.jobmeet.interview.entity.InterviewSession;
import com.jobmeet.interview.entity.JobOffer;
import com.jobmeet.interview.repository.InterviewSessionRepository;
import com.jobmeet.interview.repository.JobOfferRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InterviewAndOfferControllerTest {

    @Test
    void shouldEnforceRbacOnInterviewsAndOffers() {
        InterviewSessionRepository interviewRepo = mock(InterviewSessionRepository.class);
        JobOfferRepository offerRepo = mock(JobOfferRepository.class);
        InterviewAndOfferController controller = new InterviewAndOfferController(
                interviewRepo, offerRepo, new ObjectMapper(),
                "http://127.0.0.1:19999", "callback-test-only", "http://127.0.0.1:8106"
        );

        InterviewSession ownSession = new InterviewSession();
        ownSession.setId(10L);
        ownSession.setCandidateId(2L);
        ownSession.setCompanyId(1L);
        ownSession.setStatus("INVITED");
        when(interviewRepo.findByCandidateIdOrderByCreatedAtDesc(2L)).thenReturn(List.of(ownSession));
        when(interviewRepo.findById(10L)).thenReturn(Optional.of(ownSession));

        MockHttpServletRequest candReq = new MockHttpServletRequest();
        candReq.addHeader("X-User-Id", "2");
        candReq.addHeader("X-User-Role", "CANDIDATE");

        // 候选人不传参数查询面试/Offer 时只能看到自己的，不得触发 findAll()
        Result<List<InterviewSession>> listRes = controller.listInterviews(null, null, candReq);
        assertEquals(1, listRes.data().size());
        verify(interviewRepo, never()).findAll();

        when(offerRepo.findByCandidateIdOrderByCreatedAtDesc(2L)).thenReturn(List.of());
        Result<List<JobOffer>> offerListRes = controller.listOffers(null, null, candReq);
        assertEquals(200, offerListRes.code());
        verify(offerRepo, never()).findAll();

        // 候选人无权查企业面试列表或其他候选人面试
        BizException compEx = assertThrows(BizException.class, () -> controller.listInterviews(1L, null, candReq));
        assertEquals(40300, compEx.getCode());

        MockHttpServletRequest otherCandReq = new MockHttpServletRequest();
        otherCandReq.addHeader("X-User-Id", "99");
        otherCandReq.addHeader("X-User-Role", "CANDIDATE");
        BizException detailEx = assertThrows(BizException.class, () -> controller.getInterview(10L, otherCandReq));
        assertEquals(40300, detailEx.getCode());

        // 招聘方无权代候选人接受 Offer，且无权访问其他企业面试
        JobOffer offer = new JobOffer();
        offer.setId(20L);
        offer.setCandidateId(2L);
        offer.setCompanyId(1L);
        offer.setStatus("SENT");
        when(offerRepo.findById(20L)).thenReturn(Optional.of(offer));

        MockHttpServletRequest hrReq = new MockHttpServletRequest();
        hrReq.addHeader("X-User-Id", "1");
        hrReq.addHeader("X-User-Role", "RECRUITER");
        hrReq.addHeader("X-Company-Id", "1");
        BizException hrRespondEx = assertThrows(BizException.class,
                () -> controller.respondOffer(20L, Map.of("action", "ACCEPT"), hrReq));
        assertEquals(40300, hrRespondEx.getCode());

        // 同一 applicationId 已有进行中的面试会话时，禁止重复发起邀约
        when(interviewRepo.findByApplicationIdOrderByCreatedAtDesc(301L)).thenReturn(List.of(ownSession));
        var inviteReq = new InterviewAndOfferController.InviteInterviewRequest(
                301L, 101L, "AI工程师", 1L, 1L, 2L, "林知远", 4);
        BizException dupInviteEx = assertThrows(BizException.class, () -> controller.invite(inviteReq, hrReq));
        assertEquals(40902, dupInviteEx.getCode());
    }
}
