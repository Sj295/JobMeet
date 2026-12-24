package com.jobmeet.user;

import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.user.controller.AuthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties = {
        "INTERNAL_CALLBACK_TOKEN=callback-test-only",
        "JWT_SECRET=only-for-unit-tests-only-for-unit-tests",
        "spring.datasource.url=jdbc:h2:mem:recruit_user_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.cloud.service-registry.auto-registration.enabled=false"
})
class UserServiceTest {

    @Autowired
    private AuthController authController;

    @Test
    void shouldRegisterAndLoginSuccessfully() {
        Result<Map<String, Object>> reg = authController.register(
                new AuthController.RegisterRequest("test_cand", "123456", "测试求职者", "CANDIDATE", "a@b.com", "13800000000", null));
        assertEquals(200, reg.code());
        assertNotNull(reg.data().get("token"));

        Result<Map<String, Object>> login = authController.login(
                new AuthController.LoginRequest("test_cand", "123456"));
        assertEquals(200, login.code());
        assertNotNull(login.data().get("token"));

        var encoder = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
        assertTrue(encoder.matches("123456", "$2a$10$Noc1E41E1y2FI0nw1ZjQkuq5LrIV0vspFzBsmAlYxfCtvFiZe6Sy."));
    }

    @Test
    void shouldRejectAdminSelfRegistrationAndProtectUserList() {
        BizException adminEx = assertThrows(BizException.class, () -> authController.register(
                new AuthController.RegisterRequest("evil_admin", "123456", "越权管理员", "ADMIN", null, null, null)));
        assertEquals(40300, adminEx.getCode());

        BizException bindCompanyEx = assertThrows(BizException.class, () -> authController.register(
                new AuthController.RegisterRequest("evil_hr", "123456", "越权HR", "RECRUITER", null, null, 1L)));
        assertEquals(40300, bindCompanyEx.getCode());

        BizException shortPwdEx = assertThrows(BizException.class, () -> authController.register(
                new AuthController.RegisterRequest("short_pwd_user", "123", "短密码", "CANDIDATE", null, null, null)));
        assertEquals(40001, shortPwdEx.getCode());

        MockHttpServletRequest candReq = new MockHttpServletRequest();
        candReq.addHeader("X-User-Id", "2");
        candReq.addHeader("X-User-Role", "CANDIDATE");
        BizException listEx = assertThrows(BizException.class, () -> authController.listUsers(candReq));
        assertEquals(40300, listEx.getCode());

        MockHttpServletRequest adminReq = new MockHttpServletRequest();
        adminReq.addHeader("X-User-Id", "3");
        adminReq.addHeader("X-User-Role", "ADMIN");
        Result<List<Map<String, Object>>> users = authController.listUsers(adminReq);
        assertEquals(200, users.code());
    }
}
