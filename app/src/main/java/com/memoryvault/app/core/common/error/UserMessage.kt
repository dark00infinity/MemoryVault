package com.memoryvault.app.core.common.error

import androidx.annotation.StringRes
import com.memoryvault.app.R

/**
 * Everything the app can tell the user went wrong, as a code instead of English text. Code stays
 * language independent (it can be stored, tested and passed around); the screen turns it into the
 * user's language with [res]. [detail] fills the placeholder some messages have, such as an HTTP
 * status.
 */
enum class UserMessage(@StringRes val res: Int) {
    FILE_NOT_FOUND(R.string.error_file_not_found),
    FILE_UNREADABLE(R.string.error_file_unreadable),
    PDF_PASSWORD_PROTECTED(R.string.error_pdf_password),
    PDF_UNREADABLE(R.string.error_pdf_unreadable),
    OCR_FAILED(R.string.error_ocr_failed),
    PROCESSING_FAILED(R.string.error_processing_failed),
    UPLOAD_FAILED(R.string.error_upload_failed),
    FILE_TOO_LARGE(R.string.error_file_too_large),
    ANSWER_FAILED(R.string.error_answer_failed),
    DOWNLOAD_FAILED(R.string.error_download_failed),
    DOWNLOAD_HTTP_ERROR(R.string.error_download_http),
    DOWNLOAD_RESTARTED(R.string.error_download_restarted),
    DOWNLOAD_INTERRUPTED(R.string.error_download_interrupted),
    DOWNLOAD_EMPTY(R.string.error_download_empty),
    DOWNLOAD_CORRUPT(R.string.error_download_corrupt),
    DOWNLOAD_NO_SPACE(R.string.error_download_no_space),
    MODEL_SAVE_FAILED(R.string.error_model_save),
    DEVICE_LOW_MEMORY(R.string.error_device_memory),
    DEVICE_UNSUPPORTED_CPU(R.string.error_device_cpu),
    RECOVERY_MODE_READ_ONLY(R.string.error_recovery_read_only),
    ;

    companion object {
        /** The message for a stored code, or null when the text is not one of ours. */
        fun fromCode(code: String): UserMessage? = values().firstOrNull { it.name == code }
    }
}

/** An error whose cause the user should be told about in their own language. */
class UserFacingException(
    val kind: UserMessage,
    val detail: String? = null,
    cause: Throwable? = null,
) : Exception(kind.name, cause)
