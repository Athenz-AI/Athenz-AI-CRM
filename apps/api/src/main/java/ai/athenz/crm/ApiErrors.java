package ai.athenz.crm;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ApiErrors {
    /** The database raises SQLSTATE 54000 when a workspace limit is exceeded. */
    private static boolean limitReached(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause())
            if (cause instanceof java.sql.SQLException sql && "54000".equals(sql.getSQLState())) return true;
        return false;
    }

    @ExceptionHandler(Exception.class)
    void handle(Exception e, HttpServletRequest req, HttpServletResponse res) throws IOException {
        if (limitReached(e)) {
            res.setStatus(409);
            res.setContentType("application/json");
            res.getWriter().printf("{\"code\":\"LIMIT_REACHED\",\"message\":\"This workspace has reached its limit. Ask your provider to raise it.\",\"request_id\":\"%s\"}",
                req.getAttribute("requestId"));
            return;
        }
        int status = switch (e) {
            case DuplicateKeyException ignored -> 409;
            case org.springframework.http.converter.HttpMessageNotReadableException ignored -> 400;
            case org.springframework.web.method.annotation.MethodArgumentTypeMismatchException ignored -> 400;
            case ErrorResponse response -> response.getStatusCode().value();
            default -> 500;
        };
        if (status >= 500) org.slf4j.LoggerFactory.getLogger(getClass()).error("Request failed type={}",e.getClass().getSimpleName());
        HttpBoundary.error(req,res,status);
    }
}
