package com.jobmeet.common.exception;

import com.jobmeet.common.model.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.format.DateTimeParseException;

@RestControllerAdvice
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Void>> handleBiz(BizException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case 40100 -> HttpStatus.UNAUTHORIZED;
            case 40300 -> HttpStatus.FORBIDDEN;
            case 40400 -> HttpStatus.NOT_FOUND;
            case 40901, 40902 -> HttpStatus.CONFLICT;
            case 50301 -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status).body(Result.fail(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .findFirst()
                .orElse("请求参数校验失败");
        return ResponseEntity.badRequest().body(Result.fail(40001, msg));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            DateTimeParseException.class,
            IllegalArgumentException.class
    })
    public ResponseEntity<Result<Void>> handleBadRequest(Exception ex) {
        return ResponseEntity.badRequest().body(Result.fail(40001, "请求参数格式无效，请检查后重试"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNotFound(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.fail(40400, "请求的资源不存在"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(Result.fail(40500, "不支持的请求方法: " + ex.getMethod()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(Result.fail(41500, "不支持的 Content-Type 格式"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleMaxUpload(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(Result.fail(41300, "上传文件大小超出限制（最大 10MB）"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnexpected(Exception ex) {
        if (isDataTruncation(ex)) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Result.fail(40001, "提交字段内容过长或格式超出长度限制，请精简后重试"));
        }
        if (isDataIntegrityConflict(ex)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Result.fail(40902, "数据冲突或重复提交，请勿重复操作"));
        }
        log.error("Unhandled server exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.fail(50000, "系统繁忙，请稍后重试"));
    }

    private boolean isDataTruncation(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            String name = cursor.getClass().getSimpleName();
            String msg = cursor.getMessage() != null ? cursor.getMessage().toLowerCase() : "";
            if ("MysqlDataTruncation".equals(name)
                    || "DataTruncation".equals(name)
                    || msg.contains("data too long")
                    || msg.contains("value too long")) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private boolean isDataIntegrityConflict(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            String fullName = cursor.getClass().getName();
            String name = cursor.getClass().getSimpleName();
            if ("DataIntegrityViolationException".equals(name)
                    || "org.hibernate.exception.ConstraintViolationException".equals(fullName)
                    || "SQLIntegrityConstraintViolationException".equals(name)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
