package com.donatrack.donaciones.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private ProblemDetail buildProblem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setProperty("timestamp", Instant.now().toString());
        problem.setProperty("error", title);
        problem.setProperty("message", detail);
        return problem;
    }

    @ExceptionHandler(DireccionInvalidaException.class)
    public ProblemDetail handleDireccionInvalida(DireccionInvalidaException ex) {
        log.warn("Dirección geográfica rechazada: {}", ex.getMessage());
        ProblemDetail problem = buildProblem(HttpStatus.BAD_REQUEST, "Dirección Inválida o Inexistente", ex.getMessage());
        problem.setProperty("direccionRechazada", ex.getDireccionRechazada() != null ? ex.getDireccionRechazada() : "");
        return problem;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
        log.warn("Solicitud inválida: {}", ex.getMessage());
        return buildProblem(HttpStatus.BAD_REQUEST, "Solicitud Inválida",
                ex.getMessage() != null ? ex.getMessage() : "Argumento inválido");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableMessage(HttpMessageNotReadableException ex) {
        log.warn("Payload JSON malformado: {}", ex.getMessage());
        return buildProblem(HttpStatus.BAD_REQUEST, "Payload Inválido", "El cuerpo de la solicitud JSON no pudo ser interpretado.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidationException(MethodArgumentNotValidException ex) {
        List<Map<String, String>> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> Map.of(
                        "field", err.getField(),
                        "message", err.getDefaultMessage() != null ? err.getDefaultMessage() : "Valor inválido"
                ))
                .toList();
        log.warn("Error de validación de argumentos: {} campos inválidos", fieldErrors.size());
        ProblemDetail problem = buildProblem(HttpStatus.BAD_REQUEST, "Datos de Entrada Inválidos",
                "Existen errores de validación en los campos enviados.");
        problem.setProperty("errors", fieldErrors);
        return problem;
    }

    @ExceptionHandler(SecurityException.class)
    public ProblemDetail handleSecurityException(SecurityException ex) {
        log.warn("Acceso de seguridad bloqueado: {}", ex.getMessage());
        return buildProblem(HttpStatus.FORBIDDEN, "Acceso Denegado", "Operación no permitida.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        log.warn("Conflicto de integridad de datos en base relacional: {}", ex.getMessage());
        return buildProblem(HttpStatus.CONFLICT, "Conflicto de Integridad de Datos",
                "El registro viola una restricción de unicidad o integridad (ej. DNI o CUIT duplicado).");
    }

    @ExceptionHandler(DonacionYaAsignadaException.class)
    public ProblemDetail handleDonacionYaAsignada(DonacionYaAsignadaException ex) {
        log.warn("Conflicto de asignación concurrida: {}", ex.getMessage());
        return buildProblem(HttpStatus.CONFLICT, "Donación Ya Asignada", ex.getMessage());
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLocking(ObjectOptimisticLockingFailureException ex) {
        log.warn("Conflicto de concurrencia optimista detectado: {}", ex.getMessage());
        return buildProblem(HttpStatus.CONFLICT, "Conflicto de Concurrencia",
                "El recurso fue modificado concurrentemente por otro operador. Por favor, reintente la operación.");
    }

    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handleIllegalState(IllegalStateException ex) {
        log.warn("Conflicto de estado de negocio: {}", ex.getMessage());
        return buildProblem(HttpStatus.CONFLICT, "Conflicto de Estado de Dominio", ex.getMessage());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail handleNoResourceFound(NoResourceFoundException ex) {
        log.debug("Recurso estático no encontrado: {}", ex.getResourcePath());
        return buildProblem(HttpStatus.NOT_FOUND, "Recurso No Encontrado", "El recurso solicitado no existe.");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleGenericException(Exception ex) {
        log.error("Error interno no controlado: {}", ex.getMessage(), ex);
        return buildProblem(HttpStatus.INTERNAL_SERVER_ERROR, "Error Interno del Servidor",
                "Ocurrió un error interno inesperado. Consulte al administrador con el Correlation-Id.");
    }
}
