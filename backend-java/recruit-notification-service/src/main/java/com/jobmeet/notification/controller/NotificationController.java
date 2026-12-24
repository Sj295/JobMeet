package com.jobmeet.notification.controller;

import com.jobmeet.common.exception.BizException;
import com.jobmeet.common.model.Result;
import com.jobmeet.common.security.UserContext;
import com.jobmeet.notification.entity.NotificationMessage;
import com.jobmeet.notification.repository.NotificationMessageRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationMessageRepository repo;

    public NotificationController(NotificationMessageRepository repo) {
        this.repo = repo;
    }

    public record PushNotificationRequest(
            String eventId,
            @NotNull Long userId,
            @NotBlank String category,
            @NotBlank String title,
            @NotBlank String content
    ) {}

    @GetMapping
    public Result<List<NotificationMessage>> list(@RequestParam(required = false) Long userId, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.userId() != null && !ctx.isAdmin() && userId != null && !ctx.userId().equals(userId)) {
            throw new BizException(40300, "无权查看他人站内通知");
        }
        Long targetUid = userId != null ? userId : (ctx.userId() != null ? ctx.userId() : 2L);
        return Result.ok(repo.findByUserIdOrderByCreatedAtDesc(targetUid));
    }

    @PostMapping
    public Result<NotificationMessage> push(@Valid @RequestBody PushNotificationRequest req, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        if (ctx.isCandidate()) {
            throw new BizException(40300, "求职者无权主动推送站内通知");
        }
        String eventId = (req.eventId() != null && !req.eventId().isBlank())
                ? req.eventId()
                : "notif-" + UUID.randomUUID().toString().substring(0, 12);
        if (repo.existsByEventId(eventId)) {
            return Result.ok("幂等忽略：重复通知事件", null);
        }
        NotificationMessage msg = new NotificationMessage();
        msg.setEventId(eventId);
        msg.setUserId(req.userId());
        msg.setCategory(req.category().toUpperCase());
        msg.setTitle(req.title());
        msg.setContent(req.content());
        msg.setIsRead(0);
        return Result.ok("通知已发送", repo.save(msg));
    }

    @PostMapping("/{id}/read")
    public Result<NotificationMessage> markRead(@PathVariable Long id, HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        NotificationMessage msg = repo.findById(id)
                .orElseThrow(() -> new BizException(40400, "通知不存在: " + id));
        if (ctx.userId() != null && !ctx.isAdmin() && !ctx.userId().equals(msg.getUserId())) {
            throw new BizException(40300, "无权操作他人通知");
        }
        msg.setIsRead(1);
        return Result.ok(repo.save(msg));
    }

    @PostMapping("/read-all")
    public Result<Integer> markAllRead(HttpServletRequest request) {
        UserContext ctx = UserContext.fromRequest(request);
        Long targetUid = ctx.userId() != null ? ctx.userId() : 2L;
        List<NotificationMessage> list = repo.findByUserIdOrderByCreatedAtDesc(targetUid);
        int updated = 0;
        for (NotificationMessage m : list) {
            if (m.getIsRead() == null || m.getIsRead() == 0) {
                m.setIsRead(1);
                updated++;
            }
        }
        if (updated > 0) {
            repo.saveAll(list);
        }
        return Result.ok("已全部标为已读", updated);
    }
}
