package com.openminis.app.provider

import com.openminis.app.data.model.LLMError
import com.openminis.app.provider.contract.ProviderWireContract

/**
 * The one place an SSE failure becomes an `LLMError` (board 11).
 *
 * `ProviderWireContract.classifyStreamError` answers *what kind* of failure an
 * event is. Each wire still produced its own exception: a Responses
 * `response.failed/server_error` became a `TransientError` with no HTTP status,
 * so `isHttpServerError` was false and model-group fallback never engaged,
 * while the same failure over HTTP 500 did. Anthropic had a separate `when`
 * that got 529/500/429/401 right. This mapper removes the drift: every adapter
 * calls it with the vendor code and message, and gets the same shape the HTTP
 * path would produce.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object StreamErrorMapper {

    const val TAG = "stream-error"

    fun toError(code: String?, message: String?): LLMError {
        val rawCode = code?.trim().orEmpty().ifEmpty { "unknown" }
        val rawMessage = message?.trim().orEmpty().ifEmpty { "stream error event with no detail" }
        val detail = "[$rawCode] $rawMessage"
        return when (ProviderWireContract.classifyStreamError(rawCode, rawMessage)?.family) {
            ProviderWireContract.ErrorFamily.RATE_LIMIT ->
                LLMError.RateLimited(detail = detail)
            ProviderWireContract.ErrorFamily.CAPACITY ->
                LLMError.TransientError(detail, httpStatus = 503)
            ProviderWireContract.ErrorFamily.QUOTA ->
                LLMError.ProviderError(detail, httpStatus = 429)
            ProviderWireContract.ErrorFamily.AUTH ->
                LLMError.InvalidApiKey(detail)
            ProviderWireContract.ErrorFamily.OVERFLOW ->
                LLMError.ProviderError(detail, httpStatus = 400)
            ProviderWireContract.ErrorFamily.TRANSIENT ->
                LLMError.TransientError(detail, httpStatus = 500)
            ProviderWireContract.ErrorFamily.PERMANENT ->
                LLMError.ProviderError(detail, httpStatus = 400)
            null -> LLMError.ProviderError(detail)
        }
    }
}
