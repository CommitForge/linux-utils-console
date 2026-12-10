package io.linuxutils.dashboard.app;

import java.io.UncheckedIOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Client errors must not expose filesystem paths, submitted values or nested provider errors. */
@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException ignored) {
        return ResponseEntity.badRequest().body(Map.of("error", "Invalid input"));
    }
    @ExceptionHandler(UncheckedIOException.class)
    ResponseEntity<Map<String, String>> storage(UncheckedIOException ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "Settings storage unavailable"));
    }
    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<Map<String, String>> conflict(IllegalStateException ignored) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "Settings change cannot be applied"));
    }
}
