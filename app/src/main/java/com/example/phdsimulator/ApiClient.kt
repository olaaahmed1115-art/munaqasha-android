package com.example.phdsimulator

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Tiny JSON-over-HTTP client for the PhD simulator backend on Vercel.
 * Uses only Android built-ins (HttpURLConnection + org.json).
 *
 * IMPORTANT: [post] blocks, so always call it from a background thread.
 */
object ApiClient {

    /** Backend base URL (no trailing slash). Change here if you redeploy. */
    const val BASE_URL = "https://olaapi-plum.vercel.app"

    class ApiException(message: String) : Exception(message)

    /**
     * POST [body] as JSON to "$BASE_URL$path" (e.g. "/api/step1-registration")
     * and return the parsed JSON response.
     *
     * Throws [ApiException] with a user-readable Arabic message on any failure:
     * network error, timeout, HTTP error, or { success: false } from the API.
     * Rate-limit (429) responses get a dedicated message so the user can retry.
     */
    fun post(path: String, body: JSONObject): JSONObject {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            // A simulation step runs several agent calls; allow up to 2 minutes.
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }

        try {
            connection.outputStream.use { out ->
                out.write(body.toString().toByteArray(StandardCharsets.UTF_8))
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            } ?: ""

            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ApiException("رد غير مفهوم من السيرفر (HTTP $status). حاول مرة أخرى.")
            }

            if (status !in 200..299 || !json.optBoolean("success", false)) {
                val serverMessage = json.optJSONObject("error")?.optString("message")
                throw ApiException(
                    when {
                        status == 429 ->
                            "تم تجاوز حد الاستهلاك مؤقتًا (429). استنى دقيقة واضغط إعادة المحاولة."
                        !serverMessage.isNullOrBlank() -> serverMessage
                        else -> "حدث خطأ في السيرفر (HTTP $status)."
                    }
                )
            }
            return json
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(
                "تعذر الاتصال بالسيرفر. تأكد من الإنترنت وحاول مرة أخرى.\n(${e.message ?: e.javaClass.simpleName})"
            )
        } finally {
            connection.disconnect()
        }
    }
}
