package io.github.lanxuan.lan.store.controller;

import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(basePackageClasses = StoreErrors.class)
@Profile("admin")
public class StoreErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail business(ResponseStatusException failure) { return failure.getBody(); }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "编号已存在或记录发生冲突，请刷新后重试");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail validation(MethodArgumentNotValidException failure) {
        var field = failure.getBindingResult().getFieldError();
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, field == null ? "表单校验失败" : field.getField() + "：" + field.getDefaultMessage());
    }
}
