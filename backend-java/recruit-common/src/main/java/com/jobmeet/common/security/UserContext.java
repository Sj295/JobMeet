package com.jobmeet.common.security;

import jakarta.servlet.http.HttpServletRequest;

public record UserContext(Long userId, String username, String role, Long companyId) {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USERNAME = "X-Username";
    public static final String HEADER_ROLE = "X-User-Role";
    public static final String HEADER_COMPANY_ID = "X-Company-Id";
    public static final String HEADER_INTERNAL_TOKEN = "X-Internal-Token";

    public static UserContext fromRequest(HttpServletRequest request) {
        Long uid = parseLong(request.getHeader(HEADER_USER_ID));
        String uname = request.getHeader(HEADER_USERNAME);
        String role = request.getHeader(HEADER_ROLE);
        Long cid = parseLong(request.getHeader(HEADER_COMPANY_ID));
        return new UserContext(uid, uname, role, cid);
    }

    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }

    public boolean isRecruiter() {
        return "RECRUITER".equalsIgnoreCase(role);
    }

    public boolean isCandidate() {
        return "CANDIDATE".equalsIgnoreCase(role);
    }

    private static Long parseLong(String val) {
        if (val == null || val.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
