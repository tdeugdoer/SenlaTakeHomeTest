package com.tereshkevich.senlatakehometest.controller;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.tereshkevich.senlatakehometest.exception.InsufficientDataException;
import com.tereshkevich.senlatakehometest.exception.InvalidRequestException;
import com.tereshkevich.senlatakehometest.exception.PriceNotFoundException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;

/**
 * Translates application and framework exceptions into RFC 9457 {@link ProblemDetail} responses.
 *
 * <p>Application errors keep their dedicated handlers; standard MVC errors (unknown path,
 * unsupported HTTP method or media type, unreadable body, ...) are exposed by the framework as
 * {@link ErrorResponse} and are rendered with their own status instead of falling through to 500.
 * Only genuinely unexpected exceptions produce {@code 500 Internal Server Error}.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ProblemDetail> handleInvalidRequest(InvalidRequestException ex,
                                                               HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                            HttpServletRequest request) {
        String detail = "Invalid value for parameter '" + ex.getName() + "'";
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", detail, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingParameter(MissingServletRequestParameterException ex,
                                                                HttpServletRequest request) {
        String detail = "Required parameter '" + ex.getParameterName() + "' is missing";
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", detail, request);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleMethodValidation(HandlerMethodValidationException ex,
                                                                HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", "Request parameters are invalid", request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex,
                                                                   HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", "Request parameters are invalid", request);
    }

    @ExceptionHandler({PriceNotFoundException.class, InsufficientDataException.class})
    public ResponseEntity<ProblemDetail> handleNotFound(RuntimeException ex, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Not found", ex.getMessage(), request);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ProblemDetail> handleNoResourceFound(Exception ex, HttpServletRequest request) {
        String detail = "No resource found for path " + request.getRequestURI();
        return problem(HttpStatus.NOT_FOUND, "Not found", detail, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof ErrorResponse errorResponse) {
            return problem(errorResponse, request);
        }
        log.error("Unhandled exception while processing {} {}", request.getMethod(), request.getRequestURI(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error",
                "An unexpected error occurred", request);
    }

    private static ResponseEntity<ProblemDetail> problem(ErrorResponse errorResponse, HttpServletRequest request) {
        HttpStatusCode status = errorResponse.getStatusCode();
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status).headers(errorResponse.getHeaders());
        if (errorResponse instanceof HttpMediaTypeNotAcceptableException) {
            // no media type is acceptable for the client, so a ProblemDetail body cannot be rendered
            return builder.build();
        }
        ProblemDetail body = errorResponse.getBody();
        if (body == null) {
            return builder.build();
        }
        setInstance(body, request);
        return builder.body(body);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatusCode status, String title, String detail,
                                                         HttpServletRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setTitle(title);
        setInstance(body, request);
        return ResponseEntity.status(status).body(body);
    }

    /**
     * Sets the {@code instance} field to the request URI when it is a valid URI; otherwise leaves
     * it unset so that an unusual raw request path cannot turn the error response into a 500.
     */
    private static void setInstance(ProblemDetail body, HttpServletRequest request) {
        String requestUri = request.getRequestURI();
        if (requestUri == null) {
            return;
        }
        try {
            body.setInstance(URI.create(requestUri));
        } catch (IllegalArgumentException ex) {
            log.debug("Skipping problem instance for invalid request URI", ex);
        }
    }
}
