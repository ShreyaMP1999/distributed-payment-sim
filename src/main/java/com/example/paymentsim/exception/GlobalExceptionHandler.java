package com.example.paymentsim.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(NotFoundException.class)
  public ResponseEntity<ApiError> notFound(NotFoundException ex, HttpServletRequest req) {
    return build(HttpStatus.NOT_FOUND, ex.getMessage(), req.getRequestURI());
  }

  @ExceptionHandler(ConflictException.class)
  public ResponseEntity<ApiError> conflict(ConflictException ex, HttpServletRequest req) {
    return build(HttpStatus.CONFLICT, ex.getMessage(), req.getRequestURI());
  }

  @ExceptionHandler(BadRequestException.class)
  public ResponseEntity<ApiError> badRequest(BadRequestException ex, HttpServletRequest req) {
    return build(HttpStatus.BAD_REQUEST, ex.getMessage(), req.getRequestURI());
  }

  @ExceptionHandler(OptimisticLockingFailureException.class)
  public ResponseEntity<ApiError> optimistic(OptimisticLockingFailureException ex, HttpServletRequest req) {
    return build(HttpStatus.CONFLICT, "Concurrent update detected. Please retry.", req.getRequestURI());
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ApiError> validation(MethodArgumentNotValidException ex, HttpServletRequest req) {
    return build(HttpStatus.BAD_REQUEST, ex.getBindingResult().getFieldErrors().stream()
        .map(error -> error.getField() + " " + error.getDefaultMessage())
        .sorted()
        .collect(java.util.stream.Collectors.joining(", ")), req.getRequestURI());
  }

  @ExceptionHandler({org.springframework.web.bind.MissingRequestHeaderException.class,
      org.springframework.http.converter.HttpMessageNotReadableException.class,
      org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
      IllegalArgumentException.class})
  public ResponseEntity<ApiError> malformed(Exception ex, HttpServletRequest req) {
    return build(HttpStatus.BAD_REQUEST, "Invalid request, identifier, or amount", req.getRequestURI());
  }

  @ExceptionHandler(ArithmeticException.class)
  public ResponseEntity<ApiError> overflow(ArithmeticException ex, HttpServletRequest req) {
    return build(HttpStatus.BAD_REQUEST, "The receiving balance would exceed " + Long.MAX_VALUE + " cents.",
        req.getRequestURI());
  }

  @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
  public ResponseEntity<ApiError> integrity(Exception ex, HttpServletRequest req) {
    return build(HttpStatus.CONFLICT, "Conflicting write. Retry the request with the same Idempotency-Key.", req.getRequestURI());
  }

  @ExceptionHandler({org.springframework.web.HttpRequestMethodNotSupportedException.class,
      org.springframework.web.HttpMediaTypeNotSupportedException.class,
      org.springframework.web.servlet.resource.NoResourceFoundException.class})
  public ResponseEntity<ApiError> httpError(org.springframework.web.ErrorResponse ex, HttpServletRequest req) {
    HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
    return ResponseEntity.status(status).headers(ex.getHeaders())
        .body(new ApiError(Instant.now(), status.value(), status.getReasonPhrase(),
            status.getReasonPhrase(), req.getRequestURI()));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiError> generic(Exception ex, HttpServletRequest req) {
    return build(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error", req.getRequestURI());
  }

  private ResponseEntity<ApiError> build(HttpStatus status, String message, String path) {
    ApiError body = new ApiError(
        Instant.now(),
        status.value(),
        status.getReasonPhrase(),
        message,
        path
    );
    return ResponseEntity.status(status).body(body);
  }
}

