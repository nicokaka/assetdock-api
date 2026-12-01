package com.assetdock.api.common.error;

import com.assetdock.api.auth.application.InactiveUserAuthenticationException;
import com.assetdock.api.auth.application.InvalidCredentialsException;
import com.assetdock.api.auth.application.LockedUserAuthenticationException;
import com.assetdock.api.audit.application.InvalidAuditLogQueryException;
import com.assetdock.api.assignment.application.AssignmentAlreadyActiveException;
import com.assetdock.api.assignment.application.InvalidAssignmentRequestException;
import com.assetdock.api.asset.application.AssetAlreadyExistsException;
import com.assetdock.api.asset.application.AssetNotFoundException;
import com.assetdock.api.asset.application.InvalidAssetRequestException;
import com.assetdock.api.checkout.application.InvalidCheckoutRequestException;
import com.assetdock.api.catalog.application.CatalogItemAlreadyExistsException;
import com.assetdock.api.catalog.application.InvalidCatalogRequestException;
import com.assetdock.api.importer.application.AssetImportJobNotFoundException;
import com.assetdock.api.importer.application.InvalidAssetImportRequestException;
import com.assetdock.api.organization.application.OrganizationNotFoundException;
import com.assetdock.api.setup.application.SystemAlreadyConfiguredException;
import com.assetdock.api.user.application.EmailAlreadyInUseException;
import com.assetdock.api.user.application.InvalidUserRequestException;
import com.assetdock.api.user.application.UserNotFoundException;
import com.assetdock.api.person.application.PersonNotFoundException;
import com.assetdock.api.person.application.InvalidPersonRequestException;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GlobalExceptionHandler {

	private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	private final ProblemDetailFactory problemDetailFactory;

	public GlobalExceptionHandler(ProblemDetailFactory problemDetailFactory) {
		this.problemDetailFactory = problemDetailFactory;
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ProblemDetail> handleValidationException(
		MethodArgumentNotValidException exception,
		WebRequest request
	) {
		List<ValidationViolation> violations = exception.getBindingResult()
			.getFieldErrors()
			.stream()
			.map(this::toViolation)
			.toList();

		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Validation failed",
			"One or more request fields are invalid.",
			"urn:assetdock:problem:validation-error",
			extractPath(request),
			Map.of("violations", violations)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	ResponseEntity<ProblemDetail> handleHandlerMethodValidation(
		HandlerMethodValidationException exception,
		WebRequest request
	) {
		List<ValidationViolation> violations = exception.getParameterValidationResults()
			.stream()
			.flatMap(result -> result.getResolvableErrors().stream().map(error -> {
				String field = error instanceof FieldError fieldError
					? fieldError.getField()
					: result.getMethodParameter().getParameterName();
				String message = error.getDefaultMessage() != null ? error.getDefaultMessage() : "Invalid value";
				return new ValidationViolation(field != null ? field : "request", message);
			}))
			.toList();

		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Validation failed",
			"One or more request fields are invalid.",
			"urn:assetdock:problem:validation-error",
			extractPath(request),
			Map.of("violations", violations)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	ResponseEntity<ProblemDetail> handleConstraintViolation(
		ConstraintViolationException exception,
		WebRequest request
	) {
		List<ValidationViolation> violations = exception.getConstraintViolations()
			.stream()
			.map(violation -> new ValidationViolation(violation.getPropertyPath().toString(), violation.getMessage()))
			.toList();

		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Validation failed",
			"One or more request parameters are invalid.",
			"urn:assetdock:problem:constraint-violation",
			extractPath(request),
			Map.of("violations", violations)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler({
		HttpMessageNotReadableException.class,
		MethodArgumentTypeMismatchException.class,
		InvalidFormatException.class
	})
	ResponseEntity<ProblemDetail> handleBadRequest(Exception exception, WebRequest request) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Malformed request",
			"The request could not be understood. Check the payload and parameter formats.",
			"urn:assetdock:problem:malformed-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(NoResourceFoundException.class)
	ResponseEntity<ProblemDetail> handleNotFound(NoResourceFoundException exception, WebRequest request) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.NOT_FOUND,
			"Resource not found",
			"The requested resource does not exist.",
			"urn:assetdock:problem:not-found",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problemDetail);
	}

	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<ProblemDetail> handleAuthenticationException(
		AuthenticationException exception,
		WebRequest request
	) {
		String detail = exception.getMessage() != null && !exception.getMessage().isBlank()
			? exception.getMessage()
			: "Authentication is required to access this resource.";
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.UNAUTHORIZED,
			"Authentication required",
			detail,
			"urn:assetdock:problem:unauthenticated",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(problemDetail);
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	ResponseEntity<ProblemDetail> handleMaxUploadSizeExceeded(
		MaxUploadSizeExceededException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.PAYLOAD_TOO_LARGE,
			"Payload too large",
			"The uploaded file exceeds the maximum allowed size.",
			"urn:assetdock:problem:payload-too-large",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(problemDetail);
	}

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException exception, WebRequest request) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.FORBIDDEN,
			"Access denied",
			"You do not have permission to access this resource.",
			"urn:assetdock:problem:access-denied",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(problemDetail);
	}

	@ExceptionHandler(InvalidCredentialsException.class)
	ResponseEntity<ProblemDetail> handleInvalidCredentials(
		InvalidCredentialsException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.UNAUTHORIZED,
			"Authentication failed",
			"Invalid email or password.",
			"urn:assetdock:problem:invalid-credentials",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(problemDetail);
	}

	@ExceptionHandler(InactiveUserAuthenticationException.class)
	ResponseEntity<ProblemDetail> handleInactiveUser(
		InactiveUserAuthenticationException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.FORBIDDEN,
			"Authentication blocked",
			"Inactive users cannot authenticate.",
			"urn:assetdock:problem:user-inactive",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(problemDetail);
	}

	@ExceptionHandler(LockedUserAuthenticationException.class)
	ResponseEntity<ProblemDetail> handleLockedUser(
		LockedUserAuthenticationException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.LOCKED,
			"Authentication blocked",
			"Locked users cannot authenticate.",
			"urn:assetdock:problem:user-locked",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.LOCKED).body(problemDetail);
	}

	@ExceptionHandler(OrganizationNotFoundException.class)
	ResponseEntity<ProblemDetail> handleOrganizationNotFound(
		OrganizationNotFoundException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.NOT_FOUND,
			"Organization not found",
			"The requested organization does not exist.",
			"urn:assetdock:problem:organization-not-found",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problemDetail);
	}

	@ExceptionHandler(UserNotFoundException.class)
	ResponseEntity<ProblemDetail> handleUserNotFound(UserNotFoundException exception, WebRequest request) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.NOT_FOUND,
			"User not found",
			"The requested user does not exist.",
			"urn:assetdock:problem:user-not-found",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problemDetail);
	}

	@ExceptionHandler(PersonNotFoundException.class)
	ResponseEntity<ProblemDetail> handlePersonNotFound(PersonNotFoundException exception, WebRequest request) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.NOT_FOUND,
			"Person not found",
			"The requested person does not exist.",
			"urn:assetdock:problem:person-not-found",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problemDetail);
	}

	@ExceptionHandler(InvalidPersonRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidPersonRequest(
		InvalidPersonRequestException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid person request",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-person-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(AssetNotFoundException.class)
	ResponseEntity<ProblemDetail> handleAssetNotFound(AssetNotFoundException exception, WebRequest request) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.NOT_FOUND,
			"Asset not found",
			"The requested asset does not exist.",
			"urn:assetdock:problem:asset-not-found",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problemDetail);
	}

	@ExceptionHandler(AssetImportJobNotFoundException.class)
	ResponseEntity<ProblemDetail> handleAssetImportJobNotFound(
		AssetImportJobNotFoundException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.NOT_FOUND,
			"Asset import job not found",
			"The requested asset import job does not exist.",
			"urn:assetdock:problem:asset-import-job-not-found",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problemDetail);
	}

	@ExceptionHandler(EmailAlreadyInUseException.class)
	ResponseEntity<ProblemDetail> handleEmailAlreadyInUse(
		EmailAlreadyInUseException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.CONFLICT,
			"Email already in use",
			"The provided email is already associated with another user.",
			"urn:assetdock:problem:email-already-in-use",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.CONFLICT).body(problemDetail);
	}

	@ExceptionHandler(InvalidUserRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidUserRequest(
		InvalidUserRequestException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid user request",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-user-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(CatalogItemAlreadyExistsException.class)
	ResponseEntity<ProblemDetail> handleCatalogItemAlreadyExists(
		CatalogItemAlreadyExistsException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.CONFLICT,
			"Catalog item already exists",
			exception.getMessage(),
			"urn:assetdock:problem:catalog-item-already-exists",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.CONFLICT).body(problemDetail);
	}

	@ExceptionHandler(InvalidCatalogRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidCatalogRequest(
		InvalidCatalogRequestException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid catalog request",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-catalog-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(AssetAlreadyExistsException.class)
	ResponseEntity<ProblemDetail> handleAssetAlreadyExists(
		AssetAlreadyExistsException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.CONFLICT,
			"Asset already exists",
			exception.getMessage(),
			"urn:assetdock:problem:asset-already-exists",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.CONFLICT).body(problemDetail);
	}

	@ExceptionHandler(InvalidAssetRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidAssetRequest(
		InvalidAssetRequestException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid asset request",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-asset-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(InvalidCheckoutRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidCheckoutRequest(
		InvalidCheckoutRequestException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid checkout request",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-checkout-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(AssignmentAlreadyActiveException.class)
	ResponseEntity<ProblemDetail> handleAssignmentAlreadyActive(
		AssignmentAlreadyActiveException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.CONFLICT,
			"Assignment already active",
			exception.getMessage(),
			"urn:assetdock:problem:assignment-already-active",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.CONFLICT).body(problemDetail);
	}

	@ExceptionHandler(InvalidAssignmentRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidAssignmentRequest(
		InvalidAssignmentRequestException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid assignment request",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-assignment-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(InvalidAssetImportRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidAssetImportRequest(
		InvalidAssetImportRequestException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid asset import request",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-asset-import-request",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(InvalidAuditLogQueryException.class)
	ResponseEntity<ProblemDetail> handleInvalidAuditLogQuery(
		InvalidAuditLogQueryException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.BAD_REQUEST,
			"Invalid audit log query",
			exception.getMessage(),
			"urn:assetdock:problem:invalid-audit-log-query",
			extractPath(request)
		);

		return ResponseEntity.badRequest().body(problemDetail);
	}

	@ExceptionHandler(SystemAlreadyConfiguredException.class)
	ResponseEntity<ProblemDetail> handleSystemAlreadyConfigured(
		SystemAlreadyConfiguredException exception,
		WebRequest request
	) {
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.CONFLICT,
			"System already configured",
			exception.getMessage(),
			"urn:assetdock:problem:system-already-configured",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.CONFLICT).body(problemDetail);
	}

	@ExceptionHandler(ErrorResponseException.class)
	ResponseEntity<ProblemDetail> handleFrameworkError(ErrorResponseException exception, WebRequest request) {
		HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
		String detail = status.is4xxClientError()
			? "The request could not be processed."
			: "An unexpected internal error occurred.";

		ProblemDetail problemDetail = problemDetailFactory.create(
			status,
			"Request failed",
			detail,
			"urn:assetdock:problem:request-failed",
			extractPath(request)
		);

		return ResponseEntity.status(status).body(problemDetail);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ProblemDetail> handleUnexpectedException(Exception exception, WebRequest request) throws Exception {
		if (exception instanceof org.springframework.web.ErrorResponse ||
			exception instanceof jakarta.servlet.ServletException) {
			throw exception;
		}

		LOGGER.error("Unhandled exception at {}", extractPath(request), exception);
		ProblemDetail problemDetail = problemDetailFactory.create(
			HttpStatus.INTERNAL_SERVER_ERROR,
			"Unexpected error",
			"An unexpected internal error occurred.",
			"urn:assetdock:problem:internal-error",
			extractPath(request)
		);

		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problemDetail);
	}

	private ValidationViolation toViolation(FieldError fieldError) {
		return new ValidationViolation(fieldError.getField(), fieldError.getDefaultMessage());
	}

	private String extractPath(WebRequest request) {
		return ((ServletWebRequest) request).getRequest().getRequestURI();
	}
}
