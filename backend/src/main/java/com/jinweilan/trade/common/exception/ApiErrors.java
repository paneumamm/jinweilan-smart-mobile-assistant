package com.jinweilan.trade.common.exception;

import com.jinweilan.trade.common.response.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiErrors {
    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<Void>> handle(Exception exception) {
        if (exception instanceof org.springframework.dao.DuplicateKeyException) {
            return ResponseEntity.status(409).body(ApiResponse.error(40900, "已处理，请刷新"));
        }
        if (exception instanceof org.springframework.http.converter.HttpMessageNotReadableException) {
            return ResponseEntity.badRequest().body(ApiResponse.error(40000, "请求无效"));
        }
        if (exception instanceof org.springframework.web.server.ResponseStatusException e && e.getReason()!=null
                && e.getStatusCode().is4xxClientError()) {
            int code = e.getStatusCode().value();
            return ResponseEntity.status(code).body(ApiResponse.error(code*100, e.getReason()));
        }
        // 请求体 JSON/枚举格式错误、查询参数类型转换失败与查询条件绑定失败均属于请求无效。
        if (exception instanceof org.springframework.http.converter.HttpMessageNotReadableException
                || exception instanceof org.springframework.beans.TypeMismatchException
                || exception instanceof org.springframework.validation.BindException) {
            return ResponseEntity.badRequest().body(ApiResponse.error(40000, "请求无效"));
        }
        if (exception instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
            int status = error.getStatusCode().value();
            return ResponseEntity.status(status).body(ApiResponse.error(status * 100, "请求无效"));
        }
        log.error("Unexpected request failure", exception);
        return ResponseEntity.internalServerError().body(ApiResponse.error(50000, "服务异常"));
    }
}
