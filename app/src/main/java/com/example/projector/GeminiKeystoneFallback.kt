package com.example.projector

import android.graphics.Bitmap
import android.util.Base64
import com.example.data.KeystoneCorner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Phase 3.5: Optional Cloud AI Fallback for Low-Light Wall Corner Detection.
 * Uses pure `HttpURLConnection` against Gemini REST API (`gemini-2.5-flash`) with the
 * user's own API key from Settings — adds ZERO SDK bloat to the HY300A projector APK.
 */
object GeminiKeystoneFallback {

    private const val ENDPOINT_BASE =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key="

    suspend fun detectCornersWithGemini(
        previewBitmap: Bitmap,
        apiKey: String
    ): Result<DetectedWallQuad> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("مفتاح Gemini API غير مضاف في الإعدادات"))
        }
        var conn: HttpURLConnection? = null
        try {
            val baos = ByteArrayOutputStream()
            previewBitmap.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val prompt = """
                Find the 4 outer corners of the bright rectangular projector screen projected on the wall.
                Return ONLY raw JSON (no markdown fences) with normalized coordinates in [0.0, 1.0]:
                {"tl":[x,y],"tr":[x,y],"bl":[x,y],"br":[x,y]}
            """.trimIndent()

            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", prompt))
                                .put(
                                    JSONObject().put(
                                        "inline_data",
                                        JSONObject()
                                            .put("mime_type", "image/jpeg")
                                            .put("data", b64)
                                    )
                                )
                        )
                    )
                )
            }

            val url = URL(ENDPOINT_BASE + cleanKey)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("HTTP $code من Gemini API"))
            }

            val text = JSONObject(body)
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .replace("```json", "")
                .replace("```", "")
                .trim()

            val jsonStart = text.indexOf('{')
            val jsonEnd = text.lastIndexOf('}')
            if (jsonStart < 0 || jsonEnd <= jsonStart) {
                return@withContext Result.failure(IllegalStateException("استجابة غير متوقعة من Gemini"))
            }
            val obj = JSONObject(text.substring(jsonStart, jsonEnd + 1))

            fun parseCorner(key: String, fx: Float, fy: Float): KeystoneCorner {
                val arr = obj.optJSONArray(key) ?: return KeystoneCorner(fx, fy)
                val x = arr.optDouble(0, fx.toDouble()).toFloat().coerceIn(0.01f, 0.99f)
                val y = arr.optDouble(1, fy.toDouble()).toFloat().coerceIn(0.01f, 0.99f)
                return KeystoneCorner(x, y)
            }

            Result.success(
                DetectedWallQuad(
                    previewBitmap = previewBitmap,
                    topLeft = parseCorner("tl", 0.12f, 0.12f),
                    topRight = parseCorner("tr", 0.88f, 0.12f),
                    bottomLeft = parseCorner("bl", 0.10f, 0.88f),
                    bottomRight = parseCorner("br", 0.90f, 0.88f),
                    confidenceHint = "تم رصد الزوايا باستخدام Gemini AI — يمكنك تعديلها يدوياً إن لزم"
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }
}
