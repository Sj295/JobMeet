package com.jobmeet.common;

import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.idempotency.IdempotencyGuard;
import com.jobmeet.common.security.JwtTokenUtil;
import com.jobmeet.common.statemachine.ApplicationStatus;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class CommonCoreTest {

    @Test
    void shouldValidateStateMachineTransitions() {
        assertTrue(ApplicationStatus.SUBMITTED.canTransitionTo(ApplicationStatus.SCREENED));
        assertTrue(ApplicationStatus.SCREENED.canTransitionTo(ApplicationStatus.INTERVIEW_INVITED));
        assertTrue(ApplicationStatus.EVALUATED.canTransitionTo(ApplicationStatus.OFFER_SENT));
        assertTrue(ApplicationStatus.OFFER_SENT.canTransitionTo(ApplicationStatus.HIRED));

        // 非法跳步与终态回退应抛 40901
        BizException jumpEx = assertThrows(BizException.class,
                () -> ApplicationStatus.assertTransition(ApplicationStatus.SUBMITTED, ApplicationStatus.OFFER_SENT));
        assertEquals(40901, jumpEx.getCode());

        BizException terminalEx = assertThrows(BizException.class,
                () -> ApplicationStatus.assertTransition(ApplicationStatus.HIRED, ApplicationStatus.REJECTED));
        assertEquals(40901, terminalEx.getCode());
    }

    @Test
    void shouldGenerateAndParseJwtToken() {
        JwtTokenUtil jwt = new JwtTokenUtil("test".repeat(10), 3600);
        String token = jwt.generateToken(1L, "hr_demo", "RECRUITER", 10L);
        Claims claims = jwt.parseToken(token);
        assertEquals("hr_demo", claims.getSubject());
        assertEquals("RECRUITER", claims.get("role", String.class));
        assertEquals(1, claims.get("uid", Integer.class));
        assertEquals(10, claims.get("cid", Integer.class));
    }

    @Test
    void shouldEnforceIdempotencyGuard() {
        IdempotencyGuard guard = new IdempotencyGuard();
        assertTrue(guard.tryAcquire("apply:2:101", Duration.ofSeconds(30)));
        assertFalse(guard.tryAcquire("apply:2:101", Duration.ofSeconds(30)));
        guard.release("apply:2:101");
        assertTrue(guard.tryAcquire("apply:2:101", Duration.ofSeconds(30)));
    }
}
