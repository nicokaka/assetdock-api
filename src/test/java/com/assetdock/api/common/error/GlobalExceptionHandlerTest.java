package com.assetdock.api.common.error;

import com.assetdock.api.user.api.CreateUserRequest;
import com.assetdock.api.user.domain.UserRole;
import com.assetdock.api.user.domain.UserStatus;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

	private GlobalExceptionHandler handler;

	@BeforeEach
	void setUp() {
		ProblemDetailFactory factory = new ProblemDetailFactory(
			Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC)
		);
		handler = new GlobalExceptionHandler(factory);
	}

	@Test
	void isAnnotatedWithHighestPrecedenceOrder() {
		Order order = GlobalExceptionHandler.class.getAnnotation(Order.class);
		assertThat(order).isNotNull();
		assertThat(order.value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
	}

	@Test
	void handleValidationExceptionReturnsViolationsWithExactFieldAndMessage() throws NoSuchMethodException {
		CreateUserRequest target = new CreateUserRequest(
			null,
			"Luciana Oliveira",
			"luciana.oliveira@hebron.com.br",
			"weakpass",
			Set.of(UserRole.ORG_ADMIN),
			UserStatus.ACTIVE
		);
		BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(target, "createUserRequest");
		bindingResult.addError(new FieldError(
			"createUserRequest",
			"password",
			"Password must be 8–72 characters and contain at least one uppercase letter, one digit, and one special character."
		));
		Method dummyMethod = GlobalExceptionHandlerTest.class.getDeclaredMethod("dummyEndpoint", CreateUserRequest.class);
		MethodArgumentNotValidException exception = new MethodArgumentNotValidException(
			new MethodParameter(dummyMethod, 0),
			bindingResult
		);

		MockHttpServletRequest servletRequest = new MockHttpServletRequest("POST", "/api/v1/users");
		ResponseEntity<ProblemDetail> response = handler.handleValidationException(
			exception,
			new ServletWebRequest(servletRequest)
		);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		ProblemDetail body = response.getBody();
		assertThat(body).isNotNull();
		assertThat(body.getTitle()).isEqualTo("Validation failed");
		assertThat(body.getProperties()).containsKey("violations");
		@SuppressWarnings("unchecked")
		List<ValidationViolation> violations = (List<ValidationViolation>) body.getProperties().get("violations");
		assertThat(violations).hasSize(1);
		assertThat(violations.get(0).field()).isEqualTo("password");
		assertThat(violations.get(0).message()).contains("8–72 characters");
	}

	@SuppressWarnings("unused")
	private void dummyEndpoint(CreateUserRequest request) {
	}
}
