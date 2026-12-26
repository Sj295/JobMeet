package com.jobmeet.common.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.security.UserContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;

/** 用当前用户身份从数据所属服务核对招聘记录。依赖不可用时禁止用表单值代替。 */
@Component
public class HiringRecords {
    private final RestClient client;
    private final String jobs;
    private final String resumes;
    private final String applications;
    private final String interviews;

    public HiringRecords(@Value("${JOB_SERVICE_URL:http://127.0.0.1:8103}") String jobs,
                         @Value("${RESUME_SERVICE_URL:http://127.0.0.1:8104}") String resumes,
                         @Value("${APPLICATION_SERVICE_URL:http://127.0.0.1:8105}") String applications,
                         @Value("${INTERVIEW_SERVICE_URL:http://127.0.0.1:8106}") String interviews) {
        this.jobs = jobs;
        this.resumes = resumes;
        this.applications = applications;
        this.interviews = interviews;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(2));
        client = RestClient.builder().requestFactory(factory).build();
    }

    public JsonNode job(UserContext actor, Long id) {
        return get(actor, jobs + "/api/jobs/" + id + "?noView=true", "职位");
    }

    public JsonNode resume(UserContext actor, Long id) {
        return get(actor, resumes + "/api/resumes/" + id, "简历");
    }

    public boolean submittedToCompany(UserContext actor, Long id) {
        return get(actor, applications + "/api/applications/resumes/" + id + "/access", "投递").asBoolean();
    }

    public JsonNode application(UserContext actor, Long id) {
        return get(actor, applications + "/api/applications/" + id, "投递");
    }

    public JsonNode progress(UserContext actor, Long id) {
        return get(actor, interviews + "/api/interviews/progress/" + id, "面试及 Offer");
    }

    private JsonNode get(UserContext actor, String url, String type) {
        if (actor.userId() == null || actor.role() == null) throw new BizException(40100, "请先登录");
        try {
            var response = client.get().uri(url).headers(h -> {
                h.set(UserContext.HEADER_USER_ID, actor.userId().toString());
                h.set(UserContext.HEADER_ROLE, actor.role());
                if (actor.companyId() != null) h.set(UserContext.HEADER_COMPANY_ID, actor.companyId().toString());
            }).retrieve().body(JsonNode.class);
            if (response != null && response.path("code").asInt() == 200 && response.hasNonNull("data")) {
                return response.get("data");
            }
        } catch (HttpClientErrorException.NotFound ex) {
            throw new BizException(40400, type + "记录不存在");
        } catch (HttpClientErrorException.Forbidden ex) {
            throw new BizException(40300, "无权访问该" + type + "记录");
        } catch (RestClientException ex) {
            throw unavailable(type);
        }
        throw unavailable(type);
    }

    private BizException unavailable(String type) {
        return new BizException(50301, type + "数据暂时无法核对，请稍后重试");
    }
}
