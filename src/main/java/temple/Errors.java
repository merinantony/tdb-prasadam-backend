package temple;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class Errors {
    @ExceptionHandler(Exception.class)
    ResponseEntity<?> handle(Exception ex) {
        if (ex instanceof org.springframework.http.converter.HttpMessageNotReadableException)
            return ResponseEntity.badRequest().body(Map.of("error","Malformed JSON or invalid field type"));
        int code = ex instanceof ErrorResponse e ? e.getStatusCode().value() : 500;
        String message = code == 500 ? "Internal error" : "Invalid request";
        if (ex instanceof ResponseStatusException e) message = e.getReason();
        else if (ex instanceof MethodArgumentNotValidException e) {
            var field = e.getBindingResult().getFieldError();
            if (field != null) message = field.getField()+" "+field.getDefaultMessage();
        } else if (ex instanceof ErrorResponse e) message = e.getBody().getDetail();
        return ResponseEntity.status(code).body(Map.of("error",message == null ? "Invalid request" : message));
    }
}
