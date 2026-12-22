package com.tomato.tomato_live.exception;

import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import com.tomato.tomato_live.dto.Api.Error;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Error> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(new Error("REQUEST_REJECTED",e.getReason(),Instant.now()));
    }
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,IllegalArgumentException.class})
    public ResponseEntity<Error> invalid(Exception e) {
        return ResponseEntity.badRequest().body(new Error("INVALID_REQUEST","Invalid request body or field values",Instant.now()));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Error> conflict(DataIntegrityViolationException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new Error("CONFLICT","Record already exists or violates a constraint",Instant.now()));
    }
}