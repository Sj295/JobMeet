package com.jobmeet.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.job.controller.JobController;
import com.jobmeet.job.entity.JobPosting;
import com.jobmeet.job.repository.IntentDictionaryRepository;
import com.jobmeet.job.repository.JobPostingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobControllerTest {

    @SuppressWarnings("unchecked")
    private JobController createController(JobPostingRepository jobRepo) {
        IntentDictionaryRepository dictRepo = mock(IntentDictionaryRepository.class);
        ObjectProvider<KafkaTemplate<String, String>> kafkaProvider = mock(ObjectProvider.class);
        when(kafkaProvider.getIfAvailable()).thenReturn(null);
        return new JobController(jobRepo, dictRepo, new ObjectMapper(), kafkaProvider, "http://127.0.0.1:19999", false);
    }

    private JobPosting buildJob(Long id, Long companyId, String title, String city, int minK, int maxK, String status) {
        JobPosting job = new JobPosting();
        job.setId(id);
        job.setCompanyId(companyId);
        job.setCompanyName("星云智创");
        job.setRecruiterId(1L);
        job.setTitle(title);
        job.setCategory("后端开发");
        job.setCity(city);
        job.setSalaryMin(minK);
        job.setSalaryMax(maxK);
        job.setExperienceYears("3-5年");
        job.setEducation("本科");
        job.setSkillsJson("[\"Java\",\"Redis\"]");
        job.setDescription("负责微服务核心系统研发");
        job.setRequirements("熟悉 Java 与分布式架构");
        job.setStatus(status);
        return job;
    }

    @Test
    void shouldFilterPublicJobsToOpenOnlyAndSupportCitySalarySearch() {
        JobPostingRepository jobRepo = mock(JobPostingRepository.class);
        JobPosting openJob = buildJob(101L, 1L, "Java微服务工程师", "北京", 25, 40, "OPEN");
        when(jobRepo.findByStatusOrderByCreatedAtDesc("OPEN")).thenReturn(List.of(openJob));

        JobController controller = createController(jobRepo);

        MockHttpServletRequest publicReq = new MockHttpServletRequest("GET", "/api/jobs/public");
        Result<List<JobPosting>> pubRes = controller.listJobs(null, null, publicReq);
        assertEquals(200, pubRes.code());
        assertEquals(1, pubRes.data().size());
        verify(jobRepo, never()).findAll();

        // 搜索 "北京 25k以上" 时，薪资词 "25k以上" 不应被当作必须命中正文的技术词导致返回空结果
        Result<Map<String, Object>> searchRes = controller.intentSearch("北京 25k以上");
        assertEquals(200, searchRes.code());
        assertEquals(1, searchRes.data().get("total"));

        // 无空格紧凑查询 "北京25k以上" 也应正常命中，不能返回 0 条
        Result<Map<String, Object>> compactRes = controller.intentSearch("北京25k以上");
        assertEquals(200, compactRes.code());
        assertEquals(1, compactRes.data().get("total"));

        // 显式要求 50k以上 即使 AI 离线时也应按本地兜底薪资条件过滤掉低薪职位
        Result<Map<String, Object>> highSalaryRes = controller.intentSearch("北京50k以上");
        assertEquals(200, highSalaryRes.code());
        assertEquals(0, highSalaryRes.data().get("total"));
    }

    @Test
    void shouldKeepPlainCityAndSalarySearchesAndStillFilterUnknownKeywords() {
        JobPostingRepository jobs = mock(JobPostingRepository.class);
        when(jobs.findByStatusOrderByCreatedAtDesc("OPEN")).thenReturn(List.of(
                buildJob(1L, 1L, "开发工程师", "北京", 25, 40, "OPEN"),
                buildJob(2L, 1L, "研发实习生", "南京", 6, 10, "OPEN")));
        JobController controller = createController(jobs);
        assertEquals(1, controller.intentSearch("我想在南京找工作").data().get("total"));
        var beijing = controller.intentSearch("北京月薪25K以上的工作").data();
        assertEquals(1, beijing.get("total"));
        Map<?, ?> intent = (Map<?, ?>) beijing.get("parsedIntent");
        assertEquals("北京", intent.get("city"));
        assertEquals(25, intent.get("salaryMin"));
        assertEquals("java-local-fallback", intent.get("engine"));
        assertEquals(1, controller.intentSearch("找一份30k以上的工作").data().get("total"));
        assertEquals(0, controller.intentSearch("北京 外科医生").data().get("total"));
        assertEquals(2, controller.intentSearch("星云智创").data().get("total"));
    }

    @Test
    void shouldNormalizeMonthlySalaryWhenPythonIsOffline() {
        JobPostingRepository jobs = mock(JobPostingRepository.class);
        when(jobs.findByStatusOrderByCreatedAtDesc("OPEN")).thenReturn(List.of(
                buildJob(1L, 1L, "开发工程师", "北京", 25, 40, "OPEN"),
                buildJob(2L, 1L, "研发实习生", "北京", 6, 10, "OPEN")));
        var controller = createController(jobs);
        assertEquals(0, controller.intentSearch("北京9万以上").data().get("total"));
        assertEquals(1, controller.intentSearch("北京月薪2.5万元以上").data().get("total"));
        assertEquals(1, controller.intentSearch("北京 6000-12000元").data().get("total"));
        assertEquals(1, controller.intentSearch("北京 12000元以内").data().get("total"));
        var intent = (Map<?, ?>) controller.intentSearch("北京 3万-20K").data().get("parsedIntent");
        assertEquals(20, intent.get("salaryMin"));
        assertEquals(30, intent.get("salaryMax"));
    }

    @Test
    void shouldRejectInvalidJdInputsBeforeCallingTheModel() {
        var controller = createController(mock(JobPostingRepository.class));
        var hr = new MockHttpServletRequest();
        hr.addHeader("X-User-Role", "RECRUITER");
        for (Map<String, Object> payload : List.<Map<String, Object>>of(
                Map.of("title", "  "), Map.of("title", "开发", "salaryMin", 0),
                Map.of("title", "开发", "salaryMin", 40, "salaryMax", 20))) {
            assertEquals(40001, assertThrows(BizException.class, () -> controller.aiGenerateJd(payload, hr)).getCode());
        }
    }

    @Test
    void shouldEnforceRoleChecksOnAiGenerateAndCreateJob() {
        JobPostingRepository jobRepo = mock(JobPostingRepository.class);
        JobController controller = createController(jobRepo);

        MockHttpServletRequest candReq = new MockHttpServletRequest();
        candReq.addHeader("X-User-Id", "2");
        candReq.addHeader("X-User-Role", "CANDIDATE");
        BizException aiEx = assertThrows(BizException.class,
                () -> controller.aiGenerateJd(Map.of("title", "Java工程师"), candReq));
        assertEquals(40300, aiEx.getCode());

        MockHttpServletRequest unboundHrReq = new MockHttpServletRequest();
        unboundHrReq.addHeader("X-User-Id", "9");
        unboundHrReq.addHeader("X-User-Role", "RECRUITER");
        var createReq = new JobController.CreateJobRequest(
                1L, "公司", "Java工程师", "后端", "北京", 20, 35, "3-5年", "本科",
                List.of("Java"), "desc", "req", null, 1);
        BizException hrEx = assertThrows(BizException.class, () -> controller.createJob(createReq, unboundHrReq));
        assertEquals(40300, hrEx.getCode());

        // 求职者调用 /api/jobs 也只能看到 OPEN 职位，不能越权看到草稿/驳回职位
        JobPosting openJob = buildJob(101L, 1L, "Java微服务工程师", "北京", 25, 40, "OPEN");
        when(jobRepo.findByStatusOrderByCreatedAtDesc("OPEN")).thenReturn(List.of(openJob));
        MockHttpServletRequest candListReq = new MockHttpServletRequest("GET", "/api/jobs");
        candListReq.addHeader("X-User-Id", "2");
        candListReq.addHeader("X-User-Role", "CANDIDATE");
        Result<List<JobPosting>> candJobs = controller.listJobs(null, "DRAFT", candListReq);
        assertEquals(1, candJobs.data().size());
        verify(jobRepo, never()).findAll();

        // 招聘方不能查询其他企业的职位列表
        MockHttpServletRequest hr1Req = new MockHttpServletRequest("GET", "/api/jobs");
        hr1Req.addHeader("X-User-Id", "1");
        hr1Req.addHeader("X-User-Role", "RECRUITER");
        hr1Req.addHeader("X-Company-Id", "1");
        BizException crossCompanyEx = assertThrows(BizException.class, () -> controller.listJobs(2L, null, hr1Req));
        assertEquals(40300, crossCompanyEx.getCode());
    }
}
