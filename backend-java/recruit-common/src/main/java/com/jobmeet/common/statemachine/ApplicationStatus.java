package com.jobmeet.common.statemachine;

import com.jobmeet.common.exception.BizException;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 投递与候选人管道状态机：严格约束招聘全链路状态跃迁，防止非法跳步或终态回退。
 */
public enum ApplicationStatus {
    SUBMITTED,
    MATCHING,
    SCREENED,
    INTERVIEW_INVITED,
    AI_INTERVIEWING,
    EVALUATED,
    OFFER_SENT,
    HIRED,
    REJECTED;

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> TRANSITIONS = new EnumMap<>(ApplicationStatus.class);

    static {
        TRANSITIONS.put(SUBMITTED, EnumSet.of(MATCHING, SCREENED, REJECTED));
        TRANSITIONS.put(MATCHING, EnumSet.of(SCREENED, REJECTED));
        TRANSITIONS.put(SCREENED, EnumSet.of(INTERVIEW_INVITED, REJECTED));
        TRANSITIONS.put(INTERVIEW_INVITED, EnumSet.of(AI_INTERVIEWING, EVALUATED, REJECTED));
        TRANSITIONS.put(AI_INTERVIEWING, EnumSet.of(EVALUATED, REJECTED));
        TRANSITIONS.put(EVALUATED, EnumSet.of(OFFER_SENT, REJECTED));
        TRANSITIONS.put(OFFER_SENT, EnumSet.of(HIRED, REJECTED));
        TRANSITIONS.put(HIRED, EnumSet.noneOf(ApplicationStatus.class));
        TRANSITIONS.put(REJECTED, EnumSet.noneOf(ApplicationStatus.class));
    }

    public boolean canTransitionTo(ApplicationStatus target) {
        return target != null && TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }

    public static void assertTransition(ApplicationStatus from, ApplicationStatus to) {
        if (from == null || to == null || !from.canTransitionTo(to)) {
            throw new BizException(40901, "非法投递状态跃迁: " + from + " -> " + to);
        }
    }
}
