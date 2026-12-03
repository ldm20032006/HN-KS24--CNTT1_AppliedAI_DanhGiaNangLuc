package vn.rikkei.helpdesk.ai;

/** Ngoại lệ nội bộ báo hiệu phản hồi từ LLM hỏng cấu trúc JSON (được phép thử lại tối đa 1 lần). */
class BadAiOutputException extends RuntimeException {

    BadAiOutputException(String message) {
        super(message);
    }
}
