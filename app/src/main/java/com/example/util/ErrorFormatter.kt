package com.example.util

import org.json.JSONObject

/**
 * Structured, human-friendly error representation for UI display.
 */
data class UserFriendlyError(
    val title: String,
    val message: String,
    val isNetworkRelated: Boolean = false,
    val rawCode: String? = null
)

object ErrorFormatter {

    /**
     * Converts any raw error, exception, or JSON string into a polished,
     * human-friendly error for user-facing UI components.
     */
    fun format(
        raw: String?,
        defaultTitle: String = "Unable to Complete Action",
        defaultMessage: String = "An unexpected issue occurred. Please check your details and try again."
    ): UserFriendlyError {
        if (raw.isNullOrBlank()) {
            return UserFriendlyError(
                title = defaultTitle,
                message = defaultMessage
            )
        }

        val trimmed = raw.trim()

        // 1. Try to extract message, error_code, and details from JSON
        var extractedMsg: String? = null
        var extractedErrorCode: String? = null
        var extractedCode: String? = null

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            runCatching {
                val json = JSONObject(trimmed)
                extractedMsg = when {
                    json.has("msg") && !json.isNull("msg") -> json.getString("msg")
                    json.has("message") && !json.isNull("message") -> json.getString("message")
                    json.has("error_description") && !json.isNull("error_description") -> json.getString("error_description")
                    json.has("error") && !json.isNull("error") -> json.getString("error")
                    json.has("details") && !json.isNull("details") -> json.getString("details")
                    json.has("hint") && !json.isNull("hint") -> json.getString("hint")
                    else -> null
                }
                if (json.has("error_code") && !json.isNull("error_code")) {
                    extractedErrorCode = json.getString("error_code")
                }
                if (json.has("code") && !json.isNull("code")) {
                    extractedCode = json.get("code").toString()
                }
            }
        } else if (trimmed.contains("{") && trimmed.contains("}")) {
            // Substring JSON inside HTTP error or exception wrapper
            val startIdx = trimmed.indexOf('{')
            val endIdx = trimmed.lastIndexOf('}')
            if (startIdx in 0 until endIdx) {
                runCatching {
                    val subJson = trimmed.substring(startIdx, endIdx + 1)
                    val json = JSONObject(subJson)
                    extractedMsg = when {
                        json.has("msg") && !json.isNull("msg") -> json.getString("msg")
                        json.has("message") && !json.isNull("message") -> json.getString("message")
                        json.has("error_description") && !json.isNull("error_description") -> json.getString("error_description")
                        json.has("error") && !json.isNull("error") -> json.getString("error")
                        else -> null
                    }
                    if (json.has("error_code") && !json.isNull("error_code")) {
                        extractedErrorCode = json.getString("error_code")
                    }
                }
            }
        }

        // Combine all text candidates for keyword matching
        val combinedSearch = listOfNotNull(
            trimmed,
            extractedMsg,
            extractedErrorCode,
            extractedCode
        ).joinToString(" ").lowercase()

        // 2. Match known patterns to friendly human messages

        // Authentication & Credentials
        if (combinedSearch.contains("invalid_credentials") ||
            combinedSearch.contains("invalid login credentials") ||
            combinedSearch.contains("invalid_grant") ||
            combinedSearch.contains("wrong password") ||
            combinedSearch.contains("user not found") ||
            combinedSearch.contains("invalid email or password")
        ) {
            return UserFriendlyError(
                title = "Sign In Failed",
                message = "The email or password you entered is incorrect. Please verify your credentials and try again.",
                rawCode = extractedErrorCode ?: "invalid_credentials"
            )
        }

        if (combinedSearch.contains("email not confirmed") || combinedSearch.contains("unconfirmed_email")) {
            return UserFriendlyError(
                title = "Email Not Confirmed",
                message = "Your work account email has not been confirmed yet. Please verify the confirmation email or contact your administrator.",
                rawCode = "unconfirmed_email"
            )
        }

        if (combinedSearch.contains("valid email") || combinedSearch.contains("invalid email")) {
            return UserFriendlyError(
                title = "Invalid Email Format",
                message = "Please enter a valid work email address (e.g., name@dexlogistics.com).",
                rawCode = "invalid_email"
            )
        }

        // Session & Expiration
        if (combinedSearch.contains("jwt expired") ||
            combinedSearch.contains("token is expired") ||
            combinedSearch.contains("session expired") ||
            combinedSearch.contains("401") ||
            combinedSearch.contains("unauthorized")
        ) {
            return UserFriendlyError(
                title = "Session Expired",
                message = "Your session has expired. Please sign in again to continue.",
                rawCode = "session_expired"
            )
        }

        // Permissions & Security
        if (combinedSearch.contains("permission denied") ||
            combinedSearch.contains("row-level security") ||
            combinedSearch.contains("forbidden") ||
            combinedSearch.contains("403")
        ) {
            return UserFriendlyError(
                title = "Permission Denied",
                message = "You don't have administrative permission for this action. Please contact your system supervisor.",
                rawCode = "permission_denied"
            )
        }

        // Network & Connectivity
        if (combinedSearch.contains("unable to resolve host") ||
            combinedSearch.contains("unknownhostexception") ||
            combinedSearch.contains("connectexception") ||
            combinedSearch.contains("sockettimeoutexception") ||
            combinedSearch.contains("timeout") ||
            combinedSearch.contains("failed to connect") ||
            combinedSearch.contains("no address associated with hostname") ||
            combinedSearch.contains("network error")
        ) {
            return UserFriendlyError(
                title = "Connection Error",
                message = "Unable to reach the DEX server. Please check your internet connection or Wi-Fi and try again.",
                isNetworkRelated = true,
                rawCode = "network_error"
            )
        }

        // Duplicate records
        if (combinedSearch.contains("duplicate key") ||
            combinedSearch.contains("already exists") ||
            combinedSearch.contains("user_already_exists") ||
            combinedSearch.contains("already registered") ||
            combinedSearch.contains("409")
        ) {
            return UserFriendlyError(
                title = "Already Exists",
                message = "A record or account with these details already exists.",
                rawCode = "duplicate_entry"
            )
        }

        // Not Found
        if (combinedSearch.contains("not found") ||
            combinedSearch.contains("404") ||
            combinedSearch.contains("no records")
        ) {
            return UserFriendlyError(
                title = "Not Found",
                message = "The requested cargo record or details could not be found.",
                rawCode = "not_found"
            )
        }

        // Rate limiting
        if (combinedSearch.contains("rate limit") ||
            combinedSearch.contains("too many requests") ||
            combinedSearch.contains("429")
        ) {
            return UserFriendlyError(
                title = "Too Many Requests",
                message = "Too many attempts were made in a short time. Please wait a few moments and try again.",
                rawCode = "rate_limit"
            )
        }

        // Server errors
        if (combinedSearch.contains("500") ||
            combinedSearch.contains("502") ||
            combinedSearch.contains("503") ||
            combinedSearch.contains("internal server error") ||
            combinedSearch.contains("bad gateway")
        ) {
            return UserFriendlyError(
                title = "Server Issue",
                message = "The logistics server encountered a temporary problem. Please try again shortly.",
                rawCode = "server_error"
            )
        }

        // 3. If an extracted message exists, clean and return it
        val cleanMsg = extractedMsg ?: sanitizeRawMessage(trimmed)
        if (cleanMsg.isNotBlank() && !cleanMsg.startsWith("{") && !cleanMsg.contains("\"error_code\"")) {
            return UserFriendlyError(
                title = defaultTitle,
                message = cleanMsg.replaceFirstChar { it.uppercase() }
            )
        }

        // 4. Safe fallback
        return UserFriendlyError(
            title = defaultTitle,
            message = defaultMessage
        )
    }

    /**
     * Sanitizes raw strings by stripping accidental JSON syntax, curly braces, quotes, etc.
     */
    private fun sanitizeRawMessage(raw: String): String {
        return raw
            .replace(Regex("""^\{.*"msg"\s*:\s*"(.*?)".*\}$"""), "$1")
            .replace(Regex("""^\{.*"message"\s*:\s*"(.*?)".*\}$"""), "$1")
            .replace(Regex("""^\{.*"error"\s*:\s*"(.*?)".*\}$"""), "$1")
            .replace("{", "")
            .replace("}", "")
            .replace("\"", "")
            .trim()
    }

    /**
     * Quick helper for Toasts, Snackbars, and dialog text.
     */
    fun formatMessage(raw: String?, defaultMessage: String = "An error occurred. Please try again."): String {
        return format(raw, defaultMessage = defaultMessage).message
    }
}
