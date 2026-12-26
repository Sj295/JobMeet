package com.jobmeet.application;

import com.jobmeet.application.controller.ApplicationController;
import com.jobmeet.application.entity.JobApplication;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.client.HiringRecords;
import org.springframework.boot.test.mock.mockito.MockBean;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@TestPropertySource(properties = {
        "INTERNAL_CALLBACK_TOKEN=callback-test-only",
        "JWT_SECRET=only-for-unit-tests-only-for-unit-tests",
        "spring.datasource.url=jdbc:h2:mem:recruit_app_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.cloud.service-registry.auto-registration.enabled=false",
        "jobmeet.ai.service-url=http://127.0.0.1:19999",
        "jobmeet.kafka.enabled=false"
})
class ApplicationServiceTest {

    @Autowired
    private ApplicationController controller;

    @MockBean
    private HiringRecords records;

    @Test
    void shouldEnforceIdempotencyCallbackAndStateMachine() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-User-Id", "2");
        req.addHeader("X-Username", "cand_demo");
        req.addHeader("X-User-Role", "CANDIDATE");
        var mapper = new ObjectMapper();
        when(records.job(any(), eq(101L))).thenReturn(mapper.readTree("""
                {"title":"AI应用与智能体开发工程师","status":"OPEN","companyId":1,"recruiterId":1}
                """));
        when(records.resume(any(), eq(201L))).thenReturn(mapper.readTree("""
                {"userId":2,"fullName":"TEST","experienceYears":4}
                """));

        var submitReq = new ApplicationController.SubmitApplicationRequest(
                101L, "AI应用与智能体开发工程师", 1L, 1L, 2L, "林知远", 201L,
                "idem-test-1", List.of("Python", "LangGraph"), List.of("Python", "Java"), "4年经验", 4
        );

        Result<JobApplication> first = controller.submit(submitReq, req);
        assertEquals(200, first.code());
        Long appId = first.data().getId();
        assertEquals("SCREENED", first.data().getStatus());
        var delayed = new ApplicationController.MatchCallbackRequest(
                "match-" + appId, 7.5, "fallback", Map.of());
        assertTrue(controller.matchCallback(appId, "callback-test-only", delayed).message().contains("幂等"));
        assertEquals(first.data().getMatchScore(), controller.detail(appId, req).data().getMatchScore());

        // 相同幂等键再次请求返回既有记录，不重复创建
        Result<JobApplication> second = controller.submit(submitReq, req);
        assertEquals(appId, second.data().getId());
        var differentJob = new ApplicationController.SubmitApplicationRequest(
                102L, "另一岗位", 1L, 1L, 2L, "测试", 201L,
                "idem-test-1", List.of(), List.of(), "测试", 0);
        assertEquals(40902, assertThrows(BizException.class, () -> controller.submit(differentJob, req)).getCode());

        // Python AI 异步回调写入匹配分并推进至 SCREENED
        var cbReq = new ApplicationController.MatchCallbackRequest(
                "evt-match-1", 92.5, "fallback", Map.of("summary", "高度匹配"));
        Result<JobApplication> cbRes = controller.matchCallback(appId, "callback-test-only", cbReq);
        assertEquals("SCREENED", cbRes.data().getStatus());
        assertEquals(92.5, cbRes.data().getMatchScore());

        // 同一 eventId 重复回调应幂等忽略
        Result<JobApplication> cbDup = controller.matchCallback(appId, "callback-test-only", cbReq);
        assertTrue(cbDup.message().contains("幂等"));

        // 合法流转 SCREENED -> INTERVIEW_INVITED
        req.removeHeader("X-User-Role");
        req.addHeader("X-User-Role", "RECRUITER");
        req.addHeader("X-Company-Id", "1");
        Result<JobApplication> invited = controller.transition(
                appId, new ApplicationController.TransitionRequest("INTERVIEW_INVITED", "发起AI面试"), req);
        assertEquals("INTERVIEW_INVITED", invited.data().getStatus());
        var afterInvite = new ApplicationController.MatchCallbackRequest(
                "late-" + appId, 42.0, "fallback", Map.of());
        controller.matchCallback(appId, "callback-test-only", afterInvite);
        assertEquals(92.5, controller.detail(appId, req).data().getMatchScore());
        assertTrue(controller.logs(appId, req).data().stream().noneMatch(e -> e.getEventId().equals("late-" + appId)));

        // 非法跳步 INTERVIEW_INVITED -> HIRED 必须被状态机拦截
        BizException ex = assertThrows(BizException.class, () ->
                controller.transition(appId, new ApplicationController.TransitionRequest("HIRED", "跳步测试"), req));
        assertEquals(40901, ex.getCode());

        // 候选人不能冒充他人 candidateId 投递
        MockHttpServletRequest spoofReq = new MockHttpServletRequest();
        spoofReq.addHeader("X-User-Id", "2");
        spoofReq.addHeader("X-User-Role", "CANDIDATE");
        var spoofBody = new ApplicationController.SubmitApplicationRequest(
                102L, "Java微服务工程师", 1L, 1L, 999L, "他人", 201L,
                "idem-spoof", List.of("Java"), List.of("Java"), "经验", 3
        );
        BizException spoofEx = assertThrows(BizException.class, () -> controller.submit(spoofBody, spoofReq));
        assertEquals(40300, spoofEx.getCode());

        // 非法匹配分应被拒绝
        var badScore = new ApplicationController.MatchCallbackRequest("evt-bad-score", 150.0, "fallback", Map.of());
        BizException scoreEx = assertThrows(BizException.class, () ->
                controller.matchCallback(appId, "callback-test-only", badScore));
        assertEquals(40001, scoreEx.getCode());

        // 候选人无权将自己的投递越权推进到 OFFER_SENT 或查看其他企业投递日志
        MockHttpServletRequest candTransitionReq = new MockHttpServletRequest();
        candTransitionReq.addHeader("X-User-Id", "2");
        candTransitionReq.addHeader("X-User-Role", "CANDIDATE");
        BizException candOfferEx = assertThrows(BizException.class, () ->
                controller.transition(appId, new ApplicationController.TransitionRequest("OFFER_SENT", "自发Offer"), candTransitionReq));
        assertEquals(40300, candOfferEx.getCode());

        // 其他企业 HR 无权操作或查看该公司投递记录
        MockHttpServletRequest otherHrReq = new MockHttpServletRequest();
        otherHrReq.addHeader("X-User-Id", "4");
        otherHrReq.addHeader("X-User-Role", "RECRUITER");
        otherHrReq.addHeader("X-Company-Id", "2");
        BizException otherHrEx = assertThrows(BizException.class, () ->
                controller.logs(appId, otherHrReq));
        assertEquals(40300, otherHrEx.getCode());

        // 招聘方账号不能提交求职投递
        BizException hrApplyEx = assertThrows(BizException.class, () ->
                controller.submit(spoofBody, otherHrReq));
        assertEquals(40300, hrApplyEx.getCode());

        // 其他候选人不得通过重放他人 idempotencyKey 越权读取他人投递记录
        MockHttpServletRequest otherCandReq = new MockHttpServletRequest();
        otherCandReq.addHeader("X-User-Id", "99");
        otherCandReq.addHeader("X-User-Role", "CANDIDATE");
        var replayBody = new ApplicationController.SubmitApplicationRequest(
                101L, "AI应用与智能体开发工程师", 1L, 1L, 99L, "恶意用户", 999L,
                "idem-test-1", List.of("Python"), List.of("Python"), "经验", 2
        );
        BizException idorEx = assertThrows(BizException.class, () -> controller.submit(replayBody, otherCandReq));
        assertEquals(40902, idorEx.getCode());
    }
}
