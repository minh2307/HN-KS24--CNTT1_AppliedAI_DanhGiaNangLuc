package vn.rikkei.helpdesk.ai;

/** Ngoại lệ nội bộ báo hiệu nội dung LLM trả về không đọc được thành JSON hợp lệ. */
class InvalidAiOutputException extends RuntimeException {

    InvalidAiOutputException(String message) {
        super(message);
    }

    InvalidAiOutputException(String message, Throwable cause) {
        super(message, cause);
    }
}
