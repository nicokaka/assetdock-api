package com.assetdock.api.user.api;

import com.assetdock.api.common.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

public record AdminResetPasswordRequest(
	@NotBlank(message = "New password is required.")
	@ValidPassword
	String newPassword
) {
}
