package vn.rikkei.helpdesk.ticket;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record AssignRequest(
        @NotBlank(message = "assignee là bắt buộc")
        @Email(message = "Email không hợp lệ")
        String assignee) {
}
