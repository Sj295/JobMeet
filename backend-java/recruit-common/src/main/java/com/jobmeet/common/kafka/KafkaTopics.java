package com.jobmeet.common.kafka;

public final class KafkaTopics {
    public static final String JOB_SYNC_ES = "job.sync.es";
    public static final String APPLICATION_SUBMITTED = "application.submitted";
    public static final String AI_MATCH_RESULT = "ai.match.result";
    public static final String INTERVIEW_COMPLETED = "interview.completed";
    public static final String NOTIFICATION_DISPATCH = "notification.dispatch";

    private KafkaTopics() {
    }

    public static String dlq(String topic) {
        return topic + ".dlq";
    }
}
